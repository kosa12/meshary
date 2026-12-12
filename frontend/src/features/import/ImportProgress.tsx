import { memo } from 'react'
import { summarize, type GroupRun, type GroupStatus } from './runner'

const labels = {
  pending: 'Waiting', running: 'Importing…', finished: 'Finished', done: 'Imported', partial: 'Some files failed', failed: 'Failed', cancelled: 'Cancelled',
} as const

export function ImportProgress({ groups, running, onCancel, onRetry, onDone }: {
  groups: GroupRun[]
  running: boolean
  onCancel: () => void
  onRetry: () => void
  onDone: () => void
}) {
  const statuses = groups.map(summarize)
  const finished = statuses.filter((status) => status === 'done' || status === 'partial' || status === 'failed' || status === 'cancelled').length
  const problems = statuses.filter((status) => status === 'partial' || status === 'failed' || status === 'cancelled').length
  return (
    <div>
      <p role="status">
        {running ? `Importing: ${finished} of ${groups.length} models finished.` : problems === 0
          ? `Imported ${groups.length} ${groups.length === 1 ? 'model' : 'models'}.`
          : `${groups.length - problems} of ${groups.length} models imported; ${problems} need attention.`}
      </p>
      <progress max={groups.length} value={finished} aria-label="Import progress" />
      <ul aria-label="Import results" className="import-list">
        {groups.map((group, index) => <ImportResult key={group.key} group={group} status={statuses[index]} />)}
      </ul>
      <div className="model-actions">
        {running && <button type="button" onClick={onCancel}>Cancel import</button>}
        {!running && problems > 0 && <button type="button" onClick={onRetry}>Retry failed items</button>}
        {!running && <button type="button" onClick={onDone}>Done</button>}
      </div>
    </div>
  )
}

const ImportResult = memo(function ImportResult({ group, status }: { group: GroupRun; status: GroupStatus }) {
  const issues = group.files.filter((file) => file.status === 'failed' || file.status === 'cancelled')
  return (
    <li className="import-row">
      <strong>{group.title}</strong> {labels[status]}
      {group.error && <span role="alert"> {group.error}</span>}
      {issues.length > 0 && (
        <ul>{issues.map((file) => (
          <li key={file.id} className="file-path">{file.path}: {file.status === 'cancelled' ? 'not uploaded (cancelled)' : file.detail}</li>
        ))}</ul>
      )}
    </li>
  )
})
