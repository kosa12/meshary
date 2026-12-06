import { useEffect, useState, type FormEvent } from 'react'
import { ChevronRight, SlidersHorizontal } from 'lucide-react'
import { api, requireSuccess, write } from '../../api/client'
import { Dialog } from '../../components/Dialog'
import { Toast } from '../../components/Toast'
import { formatBytes } from './formatBytes'

type Format = { extension: string; kind: string; permitted: boolean }
type Settings = { maxFileBytes: number; ceilingBytes: number; custom: boolean; formats: Format[] }

const kindLabels: Record<string, string> = { MESH: 'Meshes', CAD: 'CAD', PROJECT: 'Slicer projects', DOCUMENT: 'Documents', IMAGE: 'Images' }
const MIB = 1024 * 1024

export function UploadSettings({ refreshSession }: { refreshSession: () => Promise<void> }) {
  const [settings, setSettings] = useState<Settings | null>(null)
  const [error, setError] = useState('')
  const [editing, setEditing] = useState(false)
  const [busy, setBusy] = useState(false)
  const [feedback, setFeedback] = useState<{ message: string; error: boolean } | null>(null)

  async function load() {
    setError('')
    try {
      const response = await fetch(`${api}/admin/settings/uploads`)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setSettings(await response.json() as Settings)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not load the upload settings.')
    }
  }

  useEffect(() => { void load() }, [])

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    try {
      const form = new FormData(event.currentTarget)
      const megabytes = String(form.get('size') ?? '').trim()
      const fields = new FormData()
      fields.set('maxFileBytes', megabytes === '' ? '' : String(Math.round(Number(megabytes) * MIB)))
      for (const extension of form.getAll('formats')) fields.append('formats', extension)
      const response = await write('PUT', '/admin/settings/uploads', fields)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setSettings(await response.json() as Settings)
      setEditing(false)
      setFeedback({ message: 'Upload settings saved.', error: false })
    } catch (failure) {
      setFeedback({ message: failure instanceof Error ? failure.message : 'The request failed.', error: true })
    } finally {
      setBusy(false)
    }
  }

  const permitted = settings?.formats.filter((format) => format.permitted) ?? []
  const groups = Object.keys(kindLabels).map((kind) => ({ kind, formats: settings?.formats.filter((format) => format.kind === kind) ?? [] }))
  return (
    <section aria-labelledby="upload-settings-title" className="settings-section" id="settings-uploads">
      <header className="settings-section-head">
        <h2 id="upload-settings-title">Uploads</h2>
        <p>The largest file a person can upload, and which file types Meshary accepts. Files already stored are not affected.</p>
      </header>
      {error && <p role="alert">{error} <button type="button" onClick={() => void load()}>Retry</button></p>}
      {!settings && !error && <p role="status">Loading upload settings…</p>}
      {settings && (
        <div className="settings-panel">
          <dl className="storage-overview">
            <dt>Largest file</dt>
            <dd>{formatBytes(settings.maxFileBytes)}{settings.custom ? '' : ' (default)'}</dd>
            <dt>Accepted file types</dt>
            <dd>{permitted.length === settings.formats.length ? 'All' : permitted.map((format) => format.extension.toUpperCase()).join(', ')}</dd>
          </dl>
          <button type="button" className="settings-action" onClick={() => setEditing(true)}>
            <SlidersHorizontal size={16} aria-hidden="true" />Change upload limits<ChevronRight size={16} aria-hidden="true" className="chevron" />
          </button>
        </div>
      )}
      {editing && settings && (
        <Dialog side title="Upload limits" onClose={() => setEditing(false)}>
          <form onSubmit={save}>
            <label>Largest file (MiB)
              <input name="size" type="number" min="0.001" max={settings.ceilingBytes / MIB} step="any"
                defaultValue={settings.custom ? settings.maxFileBytes / MIB : ''} placeholder={`${settings.ceilingBytes / MIB} (default)`} />
            </label>
            <p className="settings-hint">Leave empty to use the default. This deployment allows at most {formatBytes(settings.ceilingBytes)}.</p>
            {groups.map(({ kind, formats }) => (
              <fieldset key={kind}>
                <legend>{kindLabels[kind]}</legend>
                {formats.map((format) => (
                  <label key={format.extension} className="check">
                    <input type="checkbox" name="formats" value={format.extension} defaultChecked={format.permitted} />
                    {format.extension.toUpperCase()}
                  </label>
                ))}
              </fieldset>
            ))}
            <button disabled={busy}>Save upload settings</button>
          </form>
        </Dialog>
      )}
      {feedback && <Toast tone={feedback.error ? 'error' : 'success'} onClose={() => setFeedback(null)}>{feedback.message}</Toast>}
    </section>
  )
}
