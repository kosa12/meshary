import { lazy, Suspense, useEffect, useRef, useState } from 'react'
import { api, csrfHeader, requireSuccess } from './authApi'
import { meshFormat, type ExtractionReport, type MeshFormat } from './viewer/meshPreview'
import { uuidV7 } from './uuidV7'
import { PreviewBoundary } from './viewer/PreviewBoundary'

const MeshViewer = lazy(() => import('./viewer/MeshViewer'))

const fileKinds = { MESH: 'Mesh', CAD: 'CAD', PROJECT: 'Slicer project', DOCUMENT: 'Document', IMAGE: 'Image' }
type FileMetadata = {
  status: 'SUCCEEDED' | 'FAILED'
  dimensions: number[] | null
  unit: string | null
  triangles: number | null
  objects: number | null
  error: string | null
  updatedAt: number
}
type DraftFile = {
  id: string
  path: string
  sizeBytes: number
  kind: keyof typeof fileKinds
  createdAt: number
  format: string
  sha256: string
  metadata: FileMetadata | null
}
type PendingFile = { id: string; file: File; path: string }
type UploadItem = PendingFile & {
  status: 'waiting' | 'sending' | 'complete' | 'failed' | 'cancelled'
  percent: number | null
  detail?: string
}

async function upload(base: string, item: PendingFile, signal: AbortSignal, progress: (percent: number) => void) {
  const headers = await csrfHeader(signal)
  signal.throwIfAborted()
  await new Promise<void>((resolve, reject) => {
    const request = new XMLHttpRequest()
    request.upload.onprogress = (event) => {
      if (event.lengthComputable) progress(Math.floor(event.loaded * 100 / event.total))
    }
    request.onload = () => {
      if (request.status >= 200 && request.status < 300) resolve()
      else reject(new Error(request.response?.detail || 'Upload failed. Try again.'))
    }
    request.onerror = () => reject(new Error('The upload connection was interrupted. Try again.'))
    request.onabort = () => reject(signal.reason)
    const cancel = () => request.abort()
    request.onloadend = () => signal.removeEventListener('abort', cancel)
    request.open('PUT', `${base}/${item.id}`)
    request.responseType = 'json'
    for (const [name, value] of Object.entries(headers)) request.setRequestHeader(name, value)
    request.setRequestHeader('X-Printory-Path', encodeURIComponent(item.path))
    const body = new FormData()
    body.append('file', item.file, 'upload')
    signal.addEventListener('abort', cancel, { once: true })
    request.send(body)
  })
}

function extractionSummary(metadata: FileMetadata | null) {
  if (!metadata) return 'Not extracted yet. Open the preview or use Extract details.'
  if (metadata.status === 'FAILED') return `Extraction failed: ${metadata.error}`
  const [x, y, z] = metadata.dimensions ?? []
  const size = [x, y, z].map((value) => value.toLocaleString(undefined, { maximumSignificantDigits: 5 })).join(' × ')
  const objects = metadata.objects === null ? '' : `, ${metadata.objects} objects`
  return `${size} ${metadata.unit ?? 'file units'}, ${metadata.triangles?.toLocaleString()} triangles${objects}. Measured by your browser and advisory only.`
}

export function DraftFiles({ modelId, draftId, close, refreshSession, thumbnailSaved }: {
  modelId: string
  draftId: string
  close: () => void
  refreshSession: () => Promise<void>
  thumbnailSaved: (version: number) => void
}) {
  const base = `${api}/models/${modelId}/drafts/${draftId}/files`
  const [files, setFiles] = useState<DraftFile[] | null>(null)
  const [items, setItems] = useState<UploadItem[]>([])
  const [loading, setLoading] = useState(true)
  const [running, setRunning] = useState(false)
  const [error, setError] = useState('')
  const [preview, setPreview] = useState<(DraftFile & { format: MeshFormat }) | null>(null)
  const [metadataError, setMetadataError] = useState('')
  const [thumbnailBusy, setThumbnailBusy] = useState(false)
  const [thumbnailFeedback, setThumbnailFeedback] = useState<{ message: string; error: boolean } | null>(null)
  const controllers = useRef(new Map<string, AbortController>())

  async function load(signal?: AbortSignal) {
    setLoading(true)
    setError('')
    try {
      const response = await fetch(base, { signal })
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setFiles(await response.json() as DraftFile[])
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
    setItems((current) => [
      ...current.filter((item) => !batch.some((pending) => pending.id === item.id) && item.status !== 'complete'),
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
    controllers.current.clear()
    setRunning(false)
    await load()
  }

  function select(selection: FileList | null) {
    if (selection) void send(Array.from(selection, (file) => ({
      id: uuidV7(), file, path: file.webkitRelativePath || file.name,
    })))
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
      if (!running && !loading) select(event.dataTransfer.files)
    }}>
      <h4>Draft files</h4>
      <div className="file-drop">
        <p>Drop files here or choose files to upload.</p>
        <label>Choose files<input type="file" multiple disabled={running || loading} onChange={(event) => {
          select(event.currentTarget.files)
          event.currentTarget.value = ''
        }} /></label>
        {'webkitdirectory' in HTMLInputElement.prototype && (
          <label>Choose a folder<input type="file" webkitdirectory="" multiple disabled={running || loading}
            onChange={(event) => {
              select(event.currentTarget.files)
              event.currentTarget.value = ''
            }} /></label>
        )}
      </div>
      {items.length > 0 && <ul aria-label="Uploads">
        {items.map((item) => (
          <li key={item.id}>
            <span className="file-path">{item.path}</span>{' '}
            {item.status === 'waiting' && 'Waiting'}
            {item.status === 'sending' && (
              <progress max={100} value={item.percent ?? undefined} aria-label={`Uploading ${item.path}`} />
            )}
            {item.status === 'complete' && <span role="status">Uploaded</span>}
            {item.status === 'failed' && <span role="alert">{item.detail}</span>}
            {item.status === 'cancelled' && <span role="status">Upload cancelled in this browser</span>}
            {(item.status === 'waiting' || item.status === 'sending') && (
              <button type="button" aria-label={`Cancel upload of ${item.path}`} onClick={() => {
                controllers.current.get(item.id)?.abort()
                update(item.id, { status: 'cancelled' })
              }}>Cancel</button>
            )}
            {(item.status === 'cancelled' || item.status === 'failed') && (
              <button type="button" disabled={running || loading} aria-label={`Retry upload of ${item.path}`}
                onClick={() => void send([item])}>Retry</button>
            )}
          </li>
        ))}
      </ul>}
      {loading && <p role="status">Loading draft files…</p>}
      {error && <p role="alert">{error} <button type="button" onClick={() => void load()}>Reload files</button></p>}
      {!loading && files?.length === 0 && <p>No files in this draft.</p>}
      {files && files.length > 0 && <ul aria-label="Stored files">
        {files.map((file) => {
          const format = meshFormat(file.path)
          return (
            <li key={file.id}>
              <a className="file-path" href={`${base}/${file.id}`} download>{file.path}</a>{' '}
              <small>{fileKinds[file.kind]} · {file.sizeBytes.toLocaleString()} bytes</small>{' '}
              {format && <button type="button" aria-label={`Preview ${file.path}`}
                onClick={() => setPreview({ ...file, format })}>Preview</button>}
              <details>
                <summary>File details</summary>
                <dl className="file-details">
                  <dt>Format</dt><dd>{file.format.toUpperCase()}</dd>
                  <dt>Uploaded</dt><dd><time dateTime={new Date(file.createdAt).toISOString()}>
                    {new Date(file.createdAt).toLocaleString()}
                  </time></dd>
                  <dt>SHA-256</dt><dd><code>{file.sha256}</code></dd>
                  {format && <><dt>Geometry details</dt><dd>{extractionSummary(file.metadata)}</dd></>}
                </dl>
                {format && <button type="button" aria-label={`${file.metadata?.status === 'FAILED' ? 'Retry' : 'Run'} extraction for ${file.path}`}
                  onClick={() => setPreview({ ...file, format })}>{file.metadata?.status === 'FAILED' ? 'Retry extraction' : 'Extract details'}</button>}
              </details>
            </li>
          )
        })}
      </ul>}
      {preview && <section aria-label={`Preview of ${preview.path}`}>
        <h5 className="file-path">{preview.path}</h5>
        <button type="button" onClick={() => setPreview(null)}>Close preview</button>
        <PreviewBoundary key={preview.id}>
          <Suspense fallback={<p role="status">Loading 3D viewer…</p>}>
            <MeshViewer url={`${base}/${preview.id}`} sizeBytes={preview.sizeBytes} format={preview.format}
              onThumbnail={saveThumbnail} thumbnailBusy={thumbnailBusy}
              onExtracted={(report) => void reportMetadata(preview, report)} />
          </Suspense>
        </PreviewBoundary>
      </section>}
      <p><label>Choose thumbnail PNG (up to 512 × 512 pixels)
        <input type="file" accept="image/png,.png" disabled={thumbnailBusy} onChange={(event) => {
          const image = event.currentTarget.files?.[0]
          if (image) void saveThumbnail(image)
          event.currentTarget.value = ''
        }} />
      </label></p>
      {metadataError && <p role="alert">{metadataError}</p>}
      {thumbnailBusy && <p role="status">Saving thumbnail…</p>}
      {thumbnailFeedback && <p role={thumbnailFeedback.error ? 'alert' : 'status'}>{thumbnailFeedback.message}</p>}
      <button type="button" disabled={running || thumbnailBusy} onClick={close}>Close files</button>
    </section>
  )
}
