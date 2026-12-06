import type { UploadItem } from './types'

export function UploadList({ items, locked, onCancel, onRetry }: {
  items: UploadItem[]
  locked: boolean
  onCancel: (item: UploadItem) => void
  onRetry: (item: UploadItem) => void
}) {
  if (items.length === 0) return null
  return (
    <ul aria-label="Uploads" className="upload-list">
      {items.map((item) => (
        <li key={item.id} className="upload-row">
          <span className="file-path">{item.path}</span>{' '}
          {item.status === 'waiting' && 'Waiting'}
          {item.status === 'sending' && (
            <progress max={100} value={item.percent ?? undefined} aria-label={`Uploading ${item.path}`} />
          )}
          {item.status === 'complete' && <span role="status">Uploaded</span>}
          {item.status === 'failed' && <span role="alert">{item.detail}</span>}
          {item.status === 'cancelled' && <span role="status">Upload cancelled in this browser</span>}
          {(item.status === 'waiting' || item.status === 'sending') && (
            <button type="button" aria-label={`Cancel upload of ${item.path}`} onClick={() => onCancel(item)}>Cancel</button>
          )}
          {(item.status === 'cancelled' || item.status === 'failed') && (
            <button type="button" disabled={locked} aria-label={`Retry upload of ${item.path}`}
              onClick={() => onRetry(item)}>Retry</button>
          )}
        </li>
      ))}
    </ul>
  )
}
