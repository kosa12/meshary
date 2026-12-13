import { lazy, Suspense, useEffect, useState } from 'react'
import { X } from 'lucide-react'
import { api, csrfHeader, requireSuccess } from '../../api/client'
import type { DraftFile } from '../files/types'
import { meshFormat, type MeshFormat } from '../viewer/meshPreview'
import { PreviewBoundary } from '../viewer/PreviewBoundary'
import type { RevisionSummary } from './RevisionHistory'

const MeshViewer = lazy(() => import('../viewer/MeshViewer'))

type Target = { file: DraftFile; format: MeshFormat; url: string }

/** Previews the mesh files of a model's current published revision, the first one at first. */
export function RevisionPreview({ modelId, title, close, refreshSession, thumbnailSaved, startDraft, starting = false }: {
  modelId: string
  title: string
  startDraft?: () => void
  starting?: boolean
  close: () => void
  refreshSession: () => Promise<void>
  thumbnailSaved: (version: number) => void
}) {
  const [targets, setTargets] = useState<Target[]>([])
  const [selected, setSelected] = useState(0)
  const target = targets[selected] ?? null
  const [message, setMessage] = useState('Loading the current revision…')
  const [failed, setFailed] = useState(false)
  const [thumbnailBusy, setThumbnailBusy] = useState(false)

  useEffect(() => {
    const abort = new AbortController()
    async function find() {
      try {
        const base = `${api}/models/${modelId}/revisions`
        const listed = await fetch(base, { signal: abort.signal })
        if (listed.status === 401) return await refreshSession()
        await requireSuccess(listed)
        const current = (await listed.json() as RevisionSummary[]).find((revision) => revision.current)
        if (!current) return setMessage('This model has no published revision to preview.')
        const filesResponse = await fetch(`${base}/${current.id}/files`, { signal: abort.signal })
        if (filesResponse.status === 401) return await refreshSession()
        await requireSuccess(filesResponse)
        const files = await filesResponse.json() as DraftFile[]
        const previewable = files.flatMap((file) => {
          const format = meshFormat(file.path)
          return format ? [{ file, format, url: `${base}/${current.id}/files/${file.id}` }] : []
        })
        if (previewable.length === 0) return setMessage('The current revision has no file that can be previewed.')
        setTargets(previewable)
      } catch (failure) {
        if (!abort.signal.aborted) {
          setFailed(true)
          setMessage(failure instanceof Error ? failure.message : 'Could not load the preview.')
        }
      }
    }
    void find()
    return () => abort.abort()
  }, [modelId, refreshSession])

  async function saveThumbnail(image: Blob) {
    if (image.size > 1024 * 1024) {
      setFailed(true)
      return setMessage('The thumbnail exceeds the 1 MiB size limit.')
    }
    setThumbnailBusy(true)
    try {
      const headers = await csrfHeader()
      const response = await fetch(`${api}/models/${modelId}/thumbnail`, {
        method: 'PUT', headers: { ...headers, 'Content-Type': 'image/png' }, body: image,
      })
      if (response.status === 401) return await refreshSession()
      await requireSuccess(response)
      thumbnailSaved((await response.json() as { updatedAt: number }).updatedAt)
    } catch (failure) {
      setFailed(true)
      setMessage(failure instanceof Error ? failure.message : 'Could not save the thumbnail.')
    } finally {
      setThumbnailBusy(false)
    }
  }

  return (
    <section aria-label={`Preview of ${title}`}>
      <div className="panel-head">
        <h4 className="file-path">{target ? target.file.path : 'Preview'}</h4>
        <button type="button" className="close-button" aria-label="Close preview" title="Close preview" onClick={close}><X size={16} aria-hidden="true" />Close</button>
      </div>
      {startDraft && <div className="panel-head">
        <p className="muted">Published files are locked. Make changes in a copy.</p>
        <button type="button" disabled={starting || thumbnailBusy} onClick={startDraft}>New draft</button>
      </div>}
      {targets.length > 1 && (
        <ul aria-label="Files that can be previewed" className="preview-files">
          {targets.map((entry, index) => (
            <li key={entry.file.id}>
              <button type="button" aria-pressed={index === selected} disabled={thumbnailBusy} onClick={() => setSelected(index)}>{entry.file.path}</button>
            </li>
          ))}
        </ul>
      )}
      {!target && <p role={failed ? 'alert' : 'status'}>{message}</p>}
      {target && failed && <p role="alert">{message}</p>}
      {target && (
        <PreviewBoundary resetKey={target.file.id}>
          <Suspense fallback={<p role="status">Loading 3D viewer…</p>}>
            <MeshViewer url={target.url} sizeBytes={target.file.sizeBytes} format={target.format}
              onThumbnail={saveThumbnail} thumbnailBusy={thumbnailBusy} onExtracted={() => {}} />
          </Suspense>
        </PreviewBoundary>
      )}
    </section>
  )
}
