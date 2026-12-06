import { Eye, EyeOff, Trash2 } from 'lucide-react'
import { meshFormat, type MeshFormat } from '../viewer/meshPreview'
import { extractionSummary } from './extractionSummary'
import { fileKinds, type DraftFile } from './types'

export function StoredFileList({ base, files, previewId, onPreview, onClosePreview, onRemove, locked }: {
  base: string
  files: DraftFile[]
  /** The file open in the viewer; its button turns into the way to close the preview. */
  previewId?: string
  onPreview: (file: DraftFile & { format: MeshFormat }) => void
  onClosePreview: () => void
  onRemove: (file: DraftFile) => void
  locked: boolean
}) {
  if (files.length === 0) return null
  return (
    <ul aria-label="Stored files">
      {files.map((file) => {
        const format = meshFormat(file.path)
        return (
          <li key={file.id} className="file-row">
            <div className="file-row-main">
              <a className="file-path" href={`${base}/${file.id}`} download>{file.path}</a>
              <small>{fileKinds[file.kind]} · {file.sizeBytes.toLocaleString()} bytes</small>
            </div>
            <div className="file-row-actions">
              {format && (previewId === file.id
                ? <button type="button" className="previewing" aria-label="Close preview" aria-pressed="true"
                    onClick={onClosePreview}><EyeOff size={14} aria-hidden="true" />Hide preview</button>
                : <button type="button" aria-label={`Preview ${file.path}`}
                    onClick={() => onPreview({ ...file, format })}><Eye size={14} aria-hidden="true" />Preview</button>)}
              <button type="button" disabled={locked} aria-label={`Remove ${file.path}`} onClick={() => onRemove(file)}><Trash2 size={14} aria-hidden="true" />Remove</button>
            </div>
            <details className="file-row-details">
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
                onClick={() => onPreview({ ...file, format })}>{file.metadata?.status === 'FAILED' ? 'Retry extraction' : 'Extract details'}</button>}
            </details>
          </li>
        )
      })}
    </ul>
  )
}
