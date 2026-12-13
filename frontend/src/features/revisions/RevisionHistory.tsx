import { useCallback, useEffect, useRef, useState } from 'react'
import { MeshDiff } from './Compare'
import { FileChanges } from './FileChanges'
import type { Change } from './changes'
import { Dialog } from '../../components/Dialog'
import { meshFormat } from '../viewer/meshPreview'
import { X } from 'lucide-react'
import { api, requireSuccess, write } from '../../api/client'
import type { DraftFile } from '../files'

export type RevisionSummary = {
  id: string
  sequence: number
  changelog: string | null
  publishedAt: number
  fileCount: number
  current: boolean
}

export function RevisionHistory({ modelId, title, close, changed, refreshSession, startDraft, resumeDraft, starting = false }: {
  modelId: string
  title: string
  starting?: boolean
  startDraft?: (revision: string) => void
  resumeDraft?: () => void
  close: () => void
  changed: () => void
  refreshSession: () => Promise<void>
}) {
  const [revisions, setRevisions] = useState<RevisionSummary[] | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const files = useRef(new Map<string, Promise<DraftFile[]>>())
  const base = `${api}/models/${modelId}/revisions`

  const load = useCallback(async () => {
    try {
      const response = await fetch(base)
      if (response.status === 401) return await refreshSession()
      await requireSuccess(response)
      setRevisions(await response.json() as RevisionSummary[])
      setError('')
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not load the revision history.')
    }
  }, [base, refreshSession])

  useEffect(() => { void load() }, [load])

  // Published file lists are immutable. Adjacent revisions share the same request.
  const listFiles = useCallback((url: string) => {
    const cached = files.current.get(url)
    if (cached) return cached
    const request = fetch(url).then(async response => {
      if (response.status === 401) await refreshSession()
      await requireSuccess(response)
      return await response.json() as DraftFile[]
    }).catch(error => {
      files.current.delete(url)
      throw error
    })
    files.current.set(url, request)
    return request
  }, [refreshSession])

  async function makeCurrent(revision: RevisionSummary) {
    setBusy(true)
    setError('')
    try {
      const response = await write('PUT', `/models/${modelId}/revisions/${revision.id}/current`)
      if (response.status === 401) return await refreshSession()
      await requireSuccess(response)
      await load()
      changed()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not change the current revision.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <section aria-label={`Revision history of ${title}`}>
      <div className="panel-head">
        <h4>Revision history</h4>
        <button type="button" className="close-button" aria-label="Close history" title="Close history" disabled={busy || starting} onClick={close}>
          <X size={16} aria-hidden="true" />Close
        </button>
      </div>
      {resumeDraft && <div className="panel-head">
        <p className="muted">You already have a draft for this model.</p>
        <button type="button" disabled={busy} onClick={resumeDraft}>Resume draft</button>
      </div>}
      {startDraft && <p className="muted">Start a draft from any revision to edit a copy of its files. The current revision stays unchanged until you publish.</p>}
      {!revisions && !error && <p role="status">Loading revisions…</p>}
      {error && <p role="alert">{error}</p>}
      {revisions?.length === 0 && <p>This model has no published revisions yet.</p>}
      <ol aria-label="Revisions" className="revisions">
        {revisions?.map((revision, index) => (
          <li key={revision.id} className={revision.current ? 'revision current' : 'revision'}>
            <div className="revision-head">
              <strong className="revision-id">r{revision.sequence}</strong>{revision.current && <span className="badge">(current)</span>}
              <time dateTime={new Date(revision.publishedAt).toISOString()}>{new Date(revision.publishedAt).toLocaleString()}</time>
              <span className="revision-count">{revision.fileCount} {revision.fileCount === 1 ? 'file' : 'files'}</span>
            </div>
            {revision.changelog && <p className="model-description">{revision.changelog}</p>}
            <HistoryFiles base={base} revisions={revisions} index={index} listFiles={listFiles} />
            <div className="model-actions">
              {startDraft && <button type="button" disabled={busy || starting} onClick={() => startDraft(revision.id)}>
                Draft from r{revision.sequence}
              </button>}
              {!revision.current && <button type="button" disabled={busy || starting} onClick={() => void makeCurrent(revision)}
                aria-label={`Make r${revision.sequence} current`}>Make current</button>}
            </div>
          </li>
        ))}
      </ol>
    </section>
  )
}

function HistoryFiles({ base, revisions, index, listFiles }: {
  base: string
  revisions: RevisionSummary[]
  index: number
  listFiles: (url: string) => Promise<DraftFile[]>
}) {
  const section = useRef<HTMLDivElement>(null)
  const [visible, setVisible] = useState(typeof IntersectionObserver === 'undefined')
  const [view, setView] = useState<Change>()
  const [result, setResult] = useState<{ left: string; before: DraftFile[]; after: DraftFile[] }>()
  const [error, setError] = useState('')
  const [retry, setRetry] = useState(0)
  const revision = revisions[index]
  const prior = revisions[index + 1]
  const left = prior ? `${base}/${prior.id}/files` : ''
  const right = `${base}/${revision.id}/files`

  useEffect(() => {
    if (visible || !section.current) return
    const observer = new IntersectionObserver(entries => {
      if (entries.some(entry => entry.isIntersecting)) setVisible(true)
    }, { rootMargin: '400px' })
    observer.observe(section.current)
    return () => observer.disconnect()
  }, [visible])

  useEffect(() => {
    if (!visible) return
    let active = true
    setError('')
    Promise.all([left ? listFiles(left) : [], listFiles(right)]).then(([before, after]) => {
      if (active) setResult({ left, before, after })
    }).catch(reason => {
      if (active) setError(reason.message || 'Could not load files.')
    })
    return () => { active = false }
  }, [visible, left, right, listFiles, retry])

  return <div ref={section} className="history-files" role="group" aria-label={`Files in r${revision.sequence}`}>
    {error ? <p role="alert">{error} <button onClick={() => setRetry(retry + 1)}>Retry</button></p>
      : result?.left === left ? <FileChanges before={result.before} after={result.after}
        download={row => row.after ? `${right}/${row.after.id}` : `${left}/${row.before!.id}`}
        actions={row => row.status === 'Modified' && meshFormat(row.path) &&
          <button type="button" onClick={() => setView(row)}>View 3D</button>} />
      : <p className="muted">Loading files…</p>}
    {view && prior && <Dialog title={view.path} onClose={() => setView(undefined)}>
      <section className="compare">
        <MeshDiff view={view} left={left} right={right} from={`r${prior.sequence}`} to={`r${revision.sequence}`} />
      </section>
    </Dialog>}
  </div>
}
