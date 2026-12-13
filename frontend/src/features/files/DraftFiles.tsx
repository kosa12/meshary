import { Toast } from '../../components/Toast'
import { lazy, Suspense, useEffect, useRef, useState } from 'react'
import { FolderUp, ImageUp, Paperclip, X } from 'lucide-react'
import { Compare } from '../revisions/Compare'
import { api, csrfHeader, requireSuccess, write } from '../../api/client'
import { uuidV7 } from '../../lib/uuidV7'
import type { ExtractionReport, MeshFormat } from '../viewer/meshPreview'
import { PreviewBoundary } from '../viewer/PreviewBoundary'
import { useConfirm } from '../../components/ConfirmDialog'
import { meshFormat } from '../viewer/meshPreview'
import { PublishForm } from './PublishForm'
import { StoredFileList } from './StoredFileList'
import { UploadList } from './UploadList'
import type { DraftFile, FileMetadata, PendingFile, UploadItem } from './types'
import { ensureThumbnail } from '../thumbnails'
import { upload } from './upload'

const MeshViewer = lazy(() => import('../viewer/MeshViewer'))

export function DraftFiles({ modelId, draftId, title, revision, baseId, discarded, initialUploads = [], autoPreview = false, close, refreshSession, thumbnailSaved, published }: {
  modelId: string
  draftId: string
  title: string
  revision: number | null
  baseId?: string | null
  discarded: () => void
  initialUploads?: UploadItem[]
  /** Opens the first previewable file as soon as the list has loaded. */
  autoPreview?: boolean
  close: () => void
  refreshSession: () => Promise<void>
  thumbnailSaved: (version: number) => void
  published: (sequence: number) => void
}) {
  const base = `${api}/models/${modelId}/drafts/${draftId}/files`
  const [files, setFiles] = useState<DraftFile[] | null>(null)
  const [items, setItems] = useState(() => initialUploads.filter(item => item.status !== 'complete'))
  const [loading, setLoading] = useState(true)
  const [running, setRunning] = useState(false)
  const [error, setError] = useState('')
  const [preview, setPreview] = useState<(DraftFile & { format: MeshFormat }) | null>(null)
  const [metadataError, setMetadataError] = useState('')
  const [thumbnailBusy, setThumbnailBusy] = useState(false)
  const [comparing, setComparing] = useState(false)
  const [removing, setRemoving] = useState(false)
  const [removeError, setRemoveError] = useState('')
  const { confirm, dialog } = useConfirm()
  const [thumbnailFeedback, setThumbnailFeedback] = useState<{ message: string; error: boolean } | null>(null)
  const controllers = useRef(new Map<string, AbortController>())
  const previewPending = useRef(autoPreview)

  async function load(signal?: AbortSignal) {
    setLoading(true)
    setError('')
    try {
      const response = await fetch(base, { signal })
      if (response.status === 401) {
        await refreshSession()
        return
      }
      await requireSuccess(response)
      const loaded = await response.json() as DraftFile[]
      setFiles(loaded)
      setPreview(current => current && loaded.some(file => file.id === current.id) ? current : null)
      if (previewPending.current) {
        previewPending.current = false
        const first = loaded.find((file) => meshFormat(file.path))
        const format = first && meshFormat(first.path)
        if (first && format) setPreview({ ...first, format })
      }
      return loaded
    } catch (failure) {
      if (!signal?.aborted) setError(failure instanceof Error ? failure.message : 'Could not load draft files.')
    } finally {
      if (!signal?.aborted) setLoading(false)
    }
  }

  useEffect(() => {
    const controller = new AbortController()
    const activeUploads = controllers.current
    void load(controller.signal)
    return () => {
      controller.abort()
      activeUploads.forEach((upload) => upload.abort())
    }
  }, [base])

  function update(id: string, patch: Partial<UploadItem>) {
    setItems((current) => current.map((item) => item.id === id ? { ...item, ...patch } : item))
  }

  async function send(batch: PendingFile[]) {
    if (batch.length === 0 || controllers.current.size > 0) return
    for (const item of batch) controllers.current.set(item.id, new AbortController())
    const pending = new Set(controllers.current.keys())
    setItems((current) => [
      ...current.filter((item) => !pending.has(item.id) && item.status !== 'complete'),
      ...batch.map((item): UploadItem => ({ ...item, status: 'waiting', percent: null, detail: undefined })),
    ])
    setRunning(true)
    for (const item of batch) {
      const controller = controllers.current.get(item.id)!
      try {
        controller.signal.throwIfAborted()
        update(item.id, { status: 'sending' })
        await upload(base, item, controller.signal, (percent) => update(item.id, { percent }))
        update(item.id, { status: 'complete' })
      } catch (failure) {
        update(item.id, {
          status: controller.signal.aborted ? 'cancelled' : 'failed',
          detail: failure instanceof Error ? failure.message : 'Upload failed. Try again.',
        })
      }
    }
    const aborted = Array.from(controllers.current.values()).some((controller) => controller.signal.aborted)
    controllers.current.clear()
    setRunning(false)
    const listed = await load()
    if (!aborted) {
      const automatic = await ensureThumbnail(modelId, draftId, { files: listed })
      if (automatic.result === 'created') thumbnailSaved(automatic.updatedAt)
    }
  }

  function select(selection: FileList | null) {
    if (selection?.length === 1) {
      const replacement = selection[0]
      const path = replacement.webkitRelativePath || replacement.name
      const existing = files?.find(file => file.path.toLowerCase() === path.toLowerCase())
      if (existing) return void replace(existing, replacement)
    }
    if (selection) void send(Array.from(selection, (file) => ({
      id: uuidV7(), file, path: file.webkitRelativePath || file.name,
    })))
  }

  async function replace(file: DraftFile, replacement: File) {
    if (!replacement.name.toLowerCase().endsWith(`.${file.format.toLowerCase()}`)) {
      setRemoveError(`Choose a .${file.format} file to replace ${file.path}.`)
      return
    }
    const approved = await confirm({
      title: 'Replace draft file?',
      message: `Use ${replacement.name} for ${file.path}? The draft keeps its original path. Published files stay unchanged.`,
      confirmLabel: 'Replace file',
    })
    if (approved) await send([{ id: uuidV7(), path: file.path, file: replacement, replaces: file.id }])
  }

  async function discard() {
    const approved = await confirm({
      title: revision ? 'Discard this draft?' : 'Clear this draft?',
      message: revision ? 'All draft changes will be lost. Published revisions stay unchanged.'
        : 'All draft files will be removed. The model stays in your library with an empty draft.',
      confirmLabel: revision ? 'Discard draft' : 'Clear draft',
    })
    if (!approved) return
    setRemoving(true)
    try {
      const response = await write('DELETE', `/models/${modelId}/drafts/${draftId}`)
      if (response.status === 401) return await refreshSession()
      await requireSuccess(response)
      discarded()
    } catch (failure) {
      setRemoveError(failure instanceof Error ? failure.message : 'Could not discard draft.')
    } finally {
      setRemoving(false)
    }
  }

  async function remove(file: DraftFile) {
    const confirmed = await confirm({
      title: 'Remove this file?',
      message: `${file.path} will be removed from this draft. Published revisions keep their copy.`,
      confirmLabel: 'Remove',
    })
    if (!confirmed) return
    setRemoving(true)
    setRemoveError('')
    try {
      const headers = await csrfHeader()
      const response = await fetch(`${base}/${file.id}`, { method: 'DELETE', headers })
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setPreview((current) => current?.id === file.id ? null : current)
      await load()
    } catch (failure) {
      setRemoveError(failure instanceof Error ? failure.message : 'Could not remove the file.')
    } finally {
      setRemoving(false)
    }
  }

  async function reportMetadata(file: DraftFile, report: ExtractionReport) {
    setMetadataError('')
    try {
      const headers = await csrfHeader()
      const response = await fetch(`${base}/${file.id}/metadata`, {
        method: 'PUT', headers: { ...headers, 'Content-Type': 'application/json' }, body: JSON.stringify(report),
      })
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const metadata = await response.json() as FileMetadata
      setFiles((current) => current && current.map((entry) => entry.id === file.id ? { ...entry, metadata } : entry))
    } catch (failure) {
      setMetadataError(failure instanceof Error ? failure.message : 'Could not save the extracted details.')
    }
  }

  async function saveThumbnail(image: Blob) {
    if (image.size > 1024 * 1024) {
      setThumbnailFeedback({ message: 'The thumbnail exceeds the 1 MiB size limit.', error: true })
      return
    }
    setThumbnailBusy(true)
    setThumbnailFeedback(null)
    try {
      const headers = await csrfHeader()
      const response = await fetch(`${api}/models/${modelId}/thumbnail`, {
        method: 'PUT', headers: { ...headers, 'Content-Type': 'image/png' }, body: image,
      })
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const { updatedAt } = await response.json() as { updatedAt: number }
      thumbnailSaved(updatedAt)
      setThumbnailFeedback({ message: 'Thumbnail saved.', error: false })
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : 'Could not save the thumbnail.'
      setThumbnailFeedback({ message, error: true })
    } finally {
      setThumbnailBusy(false)
    }
  }

  return (
    <section aria-label="Draft files" onDragOver={(event) => event.preventDefault()} onDrop={(event) => {
      event.preventDefault()
      if (!(event.target as Element).closest('dialog') && !running && !loading && !removing) select(event.dataTransfer.files)
    }}>
      <div className="panel-head draft-head">
        <div>
          <h4>Draft files{files && files.length > 0 && <span className="draft-count">{files.length}</span>}</h4>
          <p className="muted">{revision === null ? 'Your first draft' : `Current revision · r${revision}`} · File changes save automatically.</p>
        </div>
        {baseId && files && <button type="button" disabled={running || loading || removing || !!error}
          onClick={() => setComparing(true)}>Compare</button>}
        {comparing && baseId && files && <Compare modelId={modelId} refreshSession={refreshSession}
          draft={{ id: draftId, baseId, files, restored: () => void load() }} close={() => setComparing(false)} />}
        <PublishForm baseId={baseId} modelId={modelId} draftId={draftId} title={title} files={files ?? []}
          incomplete={items.filter(item => item.status === 'failed' || item.status === 'cancelled').length}
          disabled={running || loading || removing || thumbnailBusy || !!error} published={published} refreshSession={refreshSession} />
        <button type="button" className="close-button" aria-label="Close files" title="Close files" disabled={running || thumbnailBusy || removing} onClick={close}>
          <X size={16} aria-hidden="true" />Close
        </button>
      </div>
      <div className="file-drop">
        <p>{files?.length === 0 ? 'Add at least one file to publish.' : 'Drop files here to add them, or onto a file to replace it.'}</p>
        <div className="pick-row">
        <label className="file-pick"><Paperclip size={16} aria-hidden="true" />Choose files<input type="file" multiple disabled={running || loading || removing} onChange={(event) => {
          select(event.currentTarget.files)
          event.currentTarget.value = ''
        }} /></label>
        {'webkitdirectory' in HTMLInputElement.prototype && (
          <label className="file-pick"><FolderUp size={16} aria-hidden="true" />Choose a folder<input type="file" webkitdirectory="" multiple disabled={running || loading || removing}
            onChange={(event) => {
              select(event.currentTarget.files)
              event.currentTarget.value = ''
            }} /></label>
        )}
        </div>
      </div>
      <UploadList items={items} locked={running || loading || removing} onRetry={(item) => void send([item])} onCancel={(item) => {
        controllers.current.get(item.id)?.abort()
        update(item.id, { status: 'cancelled' })
      }} />
      {loading && <p role="status">Loading draft files…</p>}
      {error && <p role="alert">{error} <button type="button" onClick={() => void load()}>Reload files</button></p>}
      {files && <StoredFileList base={base} files={files} previewId={preview?.id} onPreview={setPreview} onClosePreview={() => setPreview(null)} onReplace={(file, next) => void replace(file, next)} onRemove={(file) => void remove(file)} locked={running || loading || removing} />}
      {preview && <section aria-label={`Preview of ${preview.path}`}>
        <div className="panel-head">
          <h5 className="file-path">{preview.path}</h5>
        </div>
        <PreviewBoundary resetKey={preview.id}>
          <Suspense fallback={<p role="status">Loading 3D viewer…</p>}>
            <MeshViewer url={`${base}/${preview.id}`} sizeBytes={preview.sizeBytes} format={preview.format}
              onThumbnail={saveThumbnail} thumbnailBusy={thumbnailBusy}
              onExtracted={(report) => void reportMetadata(preview, report)} />
          </Suspense>
        </PreviewBoundary>
      </section>}
      <p className="thumbnail-pick"><label className="file-pick quiet"><ImageUp size={16} aria-hidden="true" />Choose thumbnail PNG (up to 512 × 512 pixels)
        <input type="file" accept="image/png,.png" disabled={thumbnailBusy} onChange={(event) => {
          const image = event.currentTarget.files?.[0]
          if (image) void saveThumbnail(image)
          event.currentTarget.value = ''
        }} />
      </label></p>
      {(revision || !!files?.length) && <div className="panel-foot">
        <button type="button" className="ghost danger-quiet" disabled={running || loading || removing || thumbnailBusy}
          onClick={() => void discard()}>{revision ? 'Discard draft' : 'Clear draft'}</button>
      </div>}
      {metadataError && <Toast tone="error" onClose={() => setMetadataError('')}>{metadataError}</Toast>}
      {removeError && <Toast tone="error" onClose={() => setRemoveError('')}>{removeError}</Toast>}
      {dialog}
      {thumbnailBusy && <p role="status">Saving thumbnail…</p>}
      {thumbnailFeedback && <Toast tone={thumbnailFeedback.error ? 'error' : 'success'} onClose={() => setThumbnailFeedback(null)}>{thumbnailFeedback.message}</Toast>}
    </section>
  )
}
