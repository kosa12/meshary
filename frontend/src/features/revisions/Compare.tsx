import { lazy, Suspense, useState } from 'react'
import { api, requireSuccess, write } from '../../api/client'
import { Dialog } from '../../components/Dialog'
import { uuidV7 } from '../../lib/uuidV7'
import type { DraftFile } from '../files/types'
import { meshFormat } from '../viewer/meshPreview'
import { PreviewBoundary } from '../viewer/PreviewBoundary'
import { FileChanges, useList } from './FileChanges'
import type { RevisionSummary } from './RevisionHistory'
import type { Change } from './changes'

const MeshComparison = lazy(() => import('../viewer/MeshComparison'))

type Draft = { id: string; baseId: string; files: DraftFile[]; restored: () => void }

export function Compare({ modelId, draft, close, refreshSession }: {
  modelId: string
  draft: Draft
  close: () => void
  refreshSession: () => Promise<void>
}) {
  const root = `${api}/models/${modelId}`
  const history = useList<RevisionSummary>(`${root}/revisions`)
  const options = history?.data ?? []
  const [from, setFrom] = useState(draft.baseId)
  const [view, setView] = useState<Change>()
  const [restore, setRestore] = useState<Change>()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const left = `${root}/revisions/${from}/files`
  const right = `${root}/drafts/${draft.id}/files`
  const before = useList<DraftFile>(left)
  const failure = error || history?.error || before?.error
  const label = (id: string) => 'r' + options.find(item => item.id === id)?.sequence

  async function restoreFile() {
    if (!restore?.before) return
    setBusy(true)
    setError('')
    try {
      const fields = new FormData()
      fields.set('revision', from)
      fields.set('source', restore.before.id)
      if (restore.after) fields.set('replaces', restore.after.id)
      const response = await write('POST', `/models/${modelId}/drafts/${draft.id}/files/${uuidV7()}/restore`, fields)
      if (response.status === 401) return await refreshSession()
      await requireSuccess(response)
      draft.restored()
      close()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not restore file.')
    } finally {
      setBusy(false)
    }
  }

  return <Dialog title="Compare draft" onClose={() => { if (!busy) close() }}>
    <section className="compare">
      {!view && <div className="compare-select">
        <label>From<select value={from} disabled={busy} onChange={event => {
          const value = event.target.value
          setFrom(value)
          setRestore(undefined)
          setError('')
        }}>{options.map(r => <option value={r.id} key={r.id}>r{r.sequence}{r.current ? ' · current' : ''}</option>)}</select></label>
        <strong>→ Draft</strong>
      </div>}
      {failure && <p role="alert">{failure}</p>}
      {restore ? <>
        <p>Restore <strong className="file-path">{restore.path}</strong> from {label(from)}? {restore.after && 'This replaces the copy in your draft.'}</p>
        <div className="panel-foot">
          <button disabled={busy} onClick={() => { setRestore(undefined); setError('') }}>Cancel</button>
          <button className="primary" disabled={busy} onClick={() => void restoreFile()}>Restore file</button>
        </div>
      </> : view?.before && view.after ? <>
        <div className="compare-file">
          <button className="ghost" onClick={() => setView(undefined)}>← All files</button>
          <h3 className="file-path">{view.path}</h3>
        </div>
        <MeshDiff view={view} left={left} right={right} from={label(from)} to="Draft" />
      </> : before?.data && options.length ?
        <FileChanges before={before.data} after={draft.files} actions={row => <>
          {row.status === 'Modified' && meshFormat(row.path) &&
            <button onClick={() => setView(row)}>View 3D</button>}
          {row.before && row.status !== 'Unchanged' &&
            <button onClick={() => setRestore(row)}>Restore</button>}
        </>} /> : !failure && <p role="status">Loading files…</p>}
    </section>
  </Dialog>
}

export function MeshDiff({ view, ...props }: {
  view: Change; left: string; right: string; from: string; to: string
}) {
  if (!view.before || !view.after) return null
  return <PreviewBoundary resetKey={view.path}>
    <Suspense fallback={<p role="status">Loading viewer…</p>}>
      <MeshComparison before={view.before} after={view.after} {...props} />
    </Suspense>
  </PreviewBoundary>
}
