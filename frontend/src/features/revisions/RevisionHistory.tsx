import { useCallback, useEffect, useState } from 'react'
import { X } from 'lucide-react'
import { api, requireSuccess, write } from '../../api/client'
import { fileKinds, type DraftFile } from '../files'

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
  const [opened, setOpened] = useState<{ revision: string; files: DraftFile[] } | null>(null)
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

  async function showFiles(revision: RevisionSummary) {
    if (opened?.revision === revision.id) return setOpened(null)
    setBusy(true)
    setError('')
    try {
      const response = await fetch(`${base}/${revision.id}/files`)
      if (response.status === 401) return await refreshSession()
      await requireSuccess(response)
      setOpened({ revision: revision.id, files: await response.json() as DraftFile[] })
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not load the files.')
    } finally {
      setBusy(false)
    }
  }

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
        {revisions?.map((revision) => (
          <li key={revision.id} className={revision.current ? 'revision current' : 'revision'}>
            <div className="revision-head">
              <strong className="revision-id">r{revision.sequence}</strong>{revision.current && <span className="badge">(current)</span>}
              <time dateTime={new Date(revision.publishedAt).toISOString()}>{new Date(revision.publishedAt).toLocaleString()}</time>
              <span className="revision-count">{revision.fileCount} {revision.fileCount === 1 ? 'file' : 'files'}</span>
            </div>
            {revision.changelog && <p className="model-description">{revision.changelog}</p>}
            <div className="model-actions">
              <button type="button" disabled={busy || starting} aria-expanded={opened?.revision === revision.id}
                onClick={() => void showFiles(revision)} aria-label={`Files in r${revision.sequence}`}>
                {opened?.revision === revision.id ? 'Hide files' : 'Show files'}
              </button>
              {startDraft && <button type="button" disabled={busy || starting} onClick={() => startDraft(revision.id)}>
                Draft from r{revision.sequence}
              </button>}
              {!revision.current && <button type="button" disabled={busy || starting} onClick={() => void makeCurrent(revision)}
                aria-label={`Make r${revision.sequence} current`}>Make current</button>}
            </div>
            {opened?.revision === revision.id && (
              <ul aria-label={`Files of r${revision.sequence}`} className="revision-files">
                {opened.files.map((file) => (
                  <li key={file.id}>
                    <a className="file-path" href={`${base}/${revision.id}/files/${file.id}`} download>{file.path}</a>{' '}
                    <small>{fileKinds[file.kind]} · {file.sizeBytes.toLocaleString()} bytes</small>
                  </li>
                ))}
              </ul>
            )}
          </li>
        ))}
      </ol>
    </section>
  )
}
