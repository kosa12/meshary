import { useRef, useState, type FormEvent } from 'react'
import { ArrowLeft, FolderUp, Paperclip, X } from 'lucide-react'
import { uuidV7 } from '../../lib/uuidV7'
import { titleFromFile } from './titleFromFile'
import { MAX_PREVIEW_BYTES } from '../viewer/meshPreview'
import { UploadList } from '../files/UploadList'
import type { PendingFile, UploadItem } from '../files/types'
import type { LibraryModel } from './types'

export function ModelForm({ model, busy, uploads = [], onSubmit, onCancel, onCancelUploads }: {
  model?: LibraryModel
  busy: boolean
  uploads?: UploadItem[]
  onSubmit: (event: FormEvent<HTMLFormElement>, files: PendingFile[]) => void
  onCancel: () => void
  onCancelUploads?: () => void
}) {
  const [files, setFiles] = useState<PendingFile[]>([])
  const [title, setTitle] = useState(model?.title ?? '')
  const [titleTouched, setTitleTouched] = useState(false)
  const [author, setAuthor] = useState(model?.author ?? '')
  const [license, setLicense] = useState(model?.license ?? '')
  const filled = useRef(false)
  const creating = !model

  function add(selection: FileList | null) {
    if (!selection) return
    // The first file of a new model names it, unless the person has typed a title already.
    if (creating && !titleTouched && files.length === 0 && selection.length > 0) {
      const first = selection[0]
      setTitle(titleFromFile(first.webkitRelativePath || first.name))
    }
    // The designer and license a 3MF names fill the empty Author and License fields, once.
    const threeMf = creating && !filled.current ? Array.from(selection).find((file) => file.name.toLowerCase().endsWith('.3mf') && file.size <= MAX_PREVIEW_BYTES) : undefined
    if (threeMf) {
      void Promise.all([threeMf.arrayBuffer(), import('../viewer/threeMf')]).then(([data, { threeMfDescription }]) => {
        const found = threeMfDescription(data)
        if (found?.designer || found?.license) filled.current = true
        if (found?.designer) setAuthor((current) => current || found.designer!.slice(0, 120))
        if (found?.license) setLicense((current) => current || found.license!.slice(0, 120))
      }, () => undefined)
    }
    // Copy now: the input is reset right after this call, which empties the live FileList.
    const picked = Array.from(selection, (file) => ({ id: uuidV7(), file, path: file.webkitRelativePath || file.name }))
    setFiles((current) => [...current, ...picked])
  }

  return (
    <form className="editor" key={model?.id ?? 'new-model'} onSubmit={(event) => onSubmit(event, files)}>
      <button type="button" className="back" disabled={busy} onClick={onCancel}><ArrowLeft size={16} aria-hidden="true" />Back to library</button>
      <h3>{model ? 'Edit model' : 'New model'}</h3>
      {creating && <p className="muted">Save a private draft first. You can add files and review them before publishing.</p>}
      <label>Title<input name="title" maxLength={120} value={title} required
        onChange={(event) => { setTitle(event.target.value); setTitleTouched(true) }} /></label>
      <label>Description<textarea name="description" maxLength={4000} defaultValue={model?.description ?? ''} rows={3} /></label>
      <div className="editor-row">
        <label>Author<input name="author" maxLength={120} value={author} onChange={(event) => setAuthor(event.target.value)} /></label>
        <label>License<input name="license" maxLength={120} value={license} onChange={(event) => setLicense(event.target.value)} /></label>
      </div>
      <label>Source URL<input name="sourceUrl" type="url" maxLength={2048} defaultValue={model?.sourceUrl ?? ''} /></label>
      {creating && (
        <fieldset className="file-drop" disabled={busy} onDragOver={(event) => event.preventDefault()}
          onDrop={(event) => { event.preventDefault(); if (!busy) add(event.dataTransfer.files) }}>
          <legend>Files</legend>
          <p>Drop files here, or choose them. You can add more files later.</p>
          <div className="toolbar">
            <label className="file-pick"><Paperclip size={16} aria-hidden="true" />Choose files
              <input type="file" multiple onChange={(event) => { add(event.currentTarget.files); event.currentTarget.value = '' }} /></label>
            {'webkitdirectory' in HTMLInputElement.prototype && (
              <label className="file-pick"><FolderUp size={16} aria-hidden="true" />Choose a folder
                <input type="file" webkitdirectory="" multiple onChange={(event) => { add(event.currentTarget.files); event.currentTarget.value = '' }} /></label>
            )}
          </div>
          {files.length > 0 && uploads.length === 0 && (
            <ul aria-label="Files to upload" className="chosen-files">
              {files.map((item) => (
                <li key={item.id}>
                  <span className="file-path">{item.path}</span>
                  <button type="button" className="icon-button" aria-label={`Remove ${item.path}`} title="Remove" onClick={() => setFiles((current) => current.filter((entry) => entry.id !== item.id))}><X size={14} aria-hidden="true" /></button>
                </li>
              ))}
            </ul>
          )}
          <UploadList items={uploads} locked onRetry={() => {}} onCancel={() => onCancelUploads?.()} />
        </fieldset>
      )}
      <div className="model-actions">
        <button type="submit" disabled={busy}>{creating && files.length > 0 ? `Save model and upload ${files.length} ${files.length === 1 ? 'file' : 'files'}` : 'Save model'}</button>
        <button type="button" disabled={busy} onClick={onCancel}>Cancel</button>
      </div>
    </form>
  )
}
