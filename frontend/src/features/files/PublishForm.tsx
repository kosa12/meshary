import { useState } from 'react'
import { ArrowRight, LockKeyhole } from 'lucide-react'
import { FileChanges, useList } from '../revisions/FileChanges'
import { api, requireSuccess, write } from '../../api/client'
import { Dialog } from '../../components/Dialog'
import { formatBytes } from '../admin/formatBytes'
import type { DraftFile } from './types'

export const MAX_CHANGELOG = 1000

export function PublishForm({ modelId, draftId, baseId, title, disabled, files, incomplete, published, refreshSession }: {
  modelId: string
  draftId: string
  baseId?: string | null
  title: string
  disabled: boolean
  files: DraftFile[]
  incomplete: number
  published: (sequence: number) => void
  refreshSession: () => Promise<void>
}) {
  const [review, setReview] = useState(false)
  const [changelog, setChangelog] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const original = useList<DraftFile>(review && baseId ? `${api}/models/${modelId}/revisions/${baseId}/files` : undefined)
  const locked = disabled || busy || files.length === 0

  async function publish() {
    if (locked) return
    setError('')
    setBusy(true)
    try {
      const fields = new FormData()
      fields.set('changelog', changelog)
      const response = await write('POST', `/models/${modelId}/drafts/${draftId}/publish`, fields)
      if (response.status === 401) return await refreshSession()
      await requireSuccess(response)
      const { sequence } = await response.json() as { sequence: number }
      setReview(false)
      published(sequence)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not publish the revision.')
    } finally {
      setBusy(false)
    }
  }

  return <>
    <button type="button" className="primary" disabled={locked} onClick={() => setReview(true)}>
      Review &amp; publish <ArrowRight size={16} aria-hidden="true" />
    </button>
    {review && <Dialog title="Publish revision" onClose={() => { if (!busy) setReview(false) }}>
      <form className="publish-review" onSubmit={(event) => { event.preventDefault(); void publish() }}>
        <div className="publish-body">
          <div>
            <h3>{title}</h3>
            <p className="muted">{files.length} {files.length === 1 ? 'file' : 'files'} · {formatBytes(files.reduce((sum, file) => sum + file.sizeBytes, 0))}</p>
          </div>
          {baseId && original?.data ? <>
            <p className="muted">Changes since the revision you started from</p>
            <FileChanges before={original.data} after={files} />
          </> : <>
            {baseId && (original?.error ? <p role="alert">Comparison unavailable. Check all files before publishing.</p>
              : <p role="status">Checking changes…</p>)}
            <ul aria-label="Files to publish">
              {files.map(file => <li key={file.id}><span className="file-path">{file.path}</span><small>{formatBytes(file.sizeBytes)}</small></li>)}
            </ul>
          </>}
          {incomplete > 0 && <p role="alert">{incomplete} {incomplete === 1 ? 'upload did' : 'uploads did'} not finish. Only saved draft files will be published.</p>}
          <label>Changelog (optional)
            <textarea value={changelog} maxLength={MAX_CHANGELOG} rows={3} disabled={busy}
              placeholder="What changed in this revision?" onChange={(event) => setChangelog(event.target.value)} />
          </label>
          <p className="publish-note"><LockKeyhole size={17} aria-hidden="true" />This becomes the current revision in your private library. Its files are locked. Start a new draft to make further changes.</p>
        </div>
        {error && <p role="alert">{error}</p>}
        <div className="panel-foot">
          <button type="button" disabled={busy} onClick={() => setReview(false)}>Back to draft</button>
          <button type="submit" disabled={locked || (!!baseId && !original)}>{busy ? 'Publishing…' : 'Publish'}</button>
        </div>
      </form>
    </Dialog>}
  </>
}
