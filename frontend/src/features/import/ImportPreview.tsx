import type { GroupMode, PlannedGroup } from './grouping'

export type PreviewGroup = PlannedGroup & { included: boolean }

export function ImportPreview({ groups, mode, skipped, onMode, onChange, onStart, onCancel }: {
  groups: PreviewGroup[]
  mode: GroupMode
  skipped: number
  onMode: (mode: GroupMode) => void
  onChange: (key: string, patch: Partial<PreviewGroup>) => void
  onStart: () => void
  onCancel: () => void
}) {
  const chosen = groups.filter((group) => group.included && group.title.trim() !== '')
  const files = chosen.reduce((total, group) => total + group.files.filter((file) => file.supported).length, 0)
  return (
    <div>
      <fieldset>
        <legend>Group files into models</legend>
        <label className="check"><input type="radio" name="import-mode" checked={mode === 'folder'} onChange={() => onMode('folder')} /> One model per folder</label>
        <label className="check"><input type="radio" name="import-mode" checked={mode === 'file'} onChange={() => onMode('file')} /> One model per file</label>
      </fieldset>
      {skipped > 0 && <p role="status">{skipped} {skipped === 1 ? 'file is' : 'files are'} not a supported type and will be skipped.</p>}
      {groups.length === 0 && <p>No supported files were found in your selection.</p>}
      <ul aria-label="Models to import" className="import-list">
        {groups.map((group) => {
          const supported = group.files.filter((file) => file.supported)
          return (
            <li key={group.key} className="import-row">
              <label className="check"><input type="checkbox" checked={group.included} aria-label={`Import ${group.title || 'untitled'}`}
                onChange={(event) => onChange(group.key, { included: event.target.checked })} /> Import</label>
              <label>Title<input value={group.title} maxLength={120} disabled={!group.included}
                onChange={(event) => onChange(group.key, { title: event.target.value })} /></label>
              <small> {supported.length} {supported.length === 1 ? 'file' : 'files'}</small>
              <details>
                <summary>Files in {group.title || 'this model'}</summary>
                <ul>{group.files.map((file) => <li key={file.id} className="file-path">{file.path}{!file.supported && ' (unsupported, skipped)'}</li>)}</ul>
              </details>
            </li>
          )
        })}
      </ul>
      <div className="model-actions">
        <button type="button" disabled={chosen.length === 0} onClick={onStart}>
          Import {chosen.length} {chosen.length === 1 ? 'model' : 'models'} ({files} {files === 1 ? 'file' : 'files'})
        </button>
        <button type="button" onClick={onCancel}>Cancel</button>
      </div>
    </div>
  )
}
