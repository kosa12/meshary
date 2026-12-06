import { meshFormat, type MeshFormat } from '../viewer/meshPreview'
import { extractionSummary } from './extractionSummary'
import { fileKinds, type DraftFile } from './types'

export function StoredFileList({ base, files, onPreview }: {
  base: string
  files: DraftFile[]
  onPreview: (file: DraftFile & { format: MeshFormat }) => void
}) {
  if (files.length === 0) return null
  return (
    <ul aria-label="Stored files">
      {files.map((file) => {
        const format = meshFormat(file.path)
        return (
          <li key={file.id}>
            <a className="file-path" href={`${base}/${file.id}`} download>{file.path}</a>{' '}
            <small>{fileKinds[file.kind]} · {file.sizeBytes.toLocaleString()} bytes</small>{' '}
            {format && <button type="button" aria-label={`Preview ${file.path}`}
              onClick={() => onPreview({ ...file, format })}>Preview</button>}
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
                onClick={() => onPreview({ ...file, format })}>{file.metadata?.status === 'FAILED' ? 'Retry extraction' : 'Extract details'}</button>}
            </details>
          </li>
        )
      })}
    </ul>
  )
}
