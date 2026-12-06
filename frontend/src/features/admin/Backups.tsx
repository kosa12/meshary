import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { CalendarClock, ChevronRight, DatabaseBackup, FolderCog } from 'lucide-react'
import { api, requireSuccess, write } from '../../api/client'
import { Dialog } from '../../components/Dialog'
import { Toast } from '../../components/Toast'
import { formatBytes } from './formatBytes'

type BackupInfo = { name: string; createdAt: string; files: number; bytes: number; problemFiles: number }
type Status = {
  directory: string | null
  directoryProblem: string | null
  running: boolean
  last: { finishedAt: string; succeeded: boolean; message: string } | null
  backups: BackupInfo[]
  schedule: { enabled: boolean; cron: string | null; keep: number | null; nextRun: string | null; timeZone: string } | null
}

const when = (iso: string) => new Date(iso).toLocaleString()

export function Backups({ refreshSession }: { refreshSession: () => Promise<void> }) {
  const [status, setStatus] = useState<Status | null>(null)
  const [error, setError] = useState('')
  const [editing, setEditing] = useState<'folder' | 'schedule' | null>(null)
  const [busy, setBusy] = useState(false)
  const [feedback, setFeedback] = useState<{ message: string; error: boolean } | null>(null)

  const load = useCallback(async () => {
    try {
      const response = await fetch(`${api}/admin/backups`)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setStatus(await response.json() as Status)
      setError('')
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not load the backup status.')
    }
  }, [refreshSession])

  useEffect(() => { void load() }, [load])
  // While a backup runs, look again every few seconds until the server says it has finished.
  useEffect(() => {
    if (!status?.running) return
    const timer = setInterval(() => void load(), 2000)
    return () => clearInterval(timer)
  }, [status?.running, load])

  function save(path: string, success: string) {
    return async (event: FormEvent<HTMLFormElement>) => {
      event.preventDefault()
      setBusy(true)
      try {
        const response = await write('PUT', path, new FormData(event.currentTarget))
        if (response.status === 401) return refreshSession()
        await requireSuccess(response)
        setStatus(await response.json() as Status)
        setEditing(null)
        setFeedback({ message: success, error: false })
      } catch (failure) {
        setFeedback({ message: failure instanceof Error ? failure.message : 'The request failed.', error: true })
      } finally {
        setBusy(false)
      }
    }
  }

  async function start() {
    setBusy(true)
    try {
      const response = await write('POST', '/admin/backups')
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      await load()
    } catch (failure) {
      setFeedback({ message: failure instanceof Error ? failure.message : 'The request failed.', error: true })
    } finally {
      setBusy(false)
    }
  }

  const newest = status?.backups[0]
  return (
    <section aria-labelledby="backups-title" className="settings-section" id="settings-backups">
      <header className="settings-section-head">
        <h2 id="backups-title">Backups</h2>
        <p>A full copy of the database, your files and thumbnails in a folder you choose. Put that folder on another disk.</p>
      </header>
      {error && <p role="alert">{error} <button type="button" onClick={() => void load()}>Retry</button></p>}
      {!status && !error && <p role="status">Loading backups…</p>}
      {status && (
        <div className="settings-panel">
          <dl className="storage-overview">
            <dt>Backup folder</dt>
            <dd>{status.directory ?? 'Not set'}</dd>
            <dt>Latest backup</dt>
            <dd>{newest ? `${when(newest.createdAt)}, ${newest.files} files, ${formatBytes(newest.bytes)}` : 'None yet'}</dd>
            <dt>Schedule</dt>
            <dd>{status.schedule?.enabled
              ? `${status.schedule.cron}, next ${status.schedule.nextRun ? when(status.schedule.nextRun) : 'unknown'} (${status.schedule.timeZone})`
              : 'Off'}</dd>
            <dt>Kept</dt>
            <dd>{status.schedule?.keep ? `The newest ${status.schedule.keep}` : 'All backups'}</dd>
          </dl>
          {status.directoryProblem && <p role="alert" className="settings-hint">{status.directoryProblem}</p>}
          {status.running && <p role="status" className="settings-hint">Backing up…</p>}
          {!status.running && status.last && (
            <p role={status.last.succeeded && !status.last.message.includes('missing') ? 'status' : 'alert'} className="settings-hint">
              {status.last.message}
            </p>
          )}
          <button type="button" className="settings-action" onClick={() => setEditing('folder')}>
            <FolderCog size={16} aria-hidden="true" />Change backup folder<ChevronRight size={16} aria-hidden="true" className="chevron" />
          </button>
          <button type="button" className="settings-action" onClick={() => setEditing('schedule')}>
            <CalendarClock size={16} aria-hidden="true" />Schedule and retention<ChevronRight size={16} aria-hidden="true" className="chevron" />
          </button>
          <button type="button" className="settings-action" disabled={busy || status.running || !status.directory || !!status.directoryProblem}
            onClick={() => void start()}>
            <DatabaseBackup size={16} aria-hidden="true" />Back up now<ChevronRight size={16} aria-hidden="true" className="chevron" />
          </button>
          {status.backups.length > 0 && (
            <ul className="backup-list" aria-label="Backups">
              {status.backups.map((backup) => (
                <li key={backup.name}><span>{when(backup.createdAt)}</span><span>{backup.files} files · {formatBytes(backup.bytes)}</span></li>
              ))}
            </ul>
          )}
        </div>
      )}
      {editing === 'folder' && status && (
        <Dialog side title="Backup folder" onClose={() => setEditing(null)}>
          <form onSubmit={save('/admin/backups/directory', 'Backup folder saved.')}>
            <label>Folder path
              <input name="directory" defaultValue={status.directory ?? ''} placeholder="/backups" autoComplete="off" spellCheck={false} />
            </label>
            <p className="settings-hint">An absolute path on the server (in Docker, a path inside the container that you mounted).
              Backups are kept in a <code>meshary</code> folder inside it, for example <code>/backups</code> becomes <code>/backups/meshary</code>.
              Meshary creates the folders if they are missing. They must be writable and separate from Meshary's own data and files.
              Leave it empty to turn backups off; existing backups stay.</p>
            <button disabled={busy}>Save backup folder</button>
          </form>
        </Dialog>
      )}
      {editing === 'schedule' && status && (
        <Dialog side title="Schedule and retention" onClose={() => setEditing(null)}>
          <form onSubmit={save('/admin/backups/schedule', 'Backup schedule saved.')}>
            <label className="check"><input type="checkbox" name="enabled" value="true" defaultChecked={status.schedule?.enabled ?? false} />Back up automatically</label>
            <label>Cron expression
              <input name="cron" defaultValue={status.schedule?.cron ?? ''} placeholder="0 3 * * *" autoComplete="off" spellCheck={false} />
            </label>
            <p className="settings-hint">Minute, hour, day of month, month, day of week. <code>0 3 * * *</code> is every day at 03:00,
              <code> 30 2 * * 0</code> every Sunday at 02:30, <code>@daily</code> midnight. Times use the server's time zone
              ({status.schedule?.timeZone}). Backups must be at least 15 minutes apart. A run missed while Meshary is stopped is not made up.</p>
            <label>Keep the newest
              <input name="keep" type="number" min="1" max="1000" defaultValue={status.schedule?.keep ?? ''} placeholder="All" />
            </label>
            <p className="settings-hint">After every complete backup, older ones beyond this number are deleted from the backup folder.
              Leave empty to keep them all. A backup that left files out never deletes older ones.</p>
            <button disabled={busy}>Save schedule</button>
          </form>
        </Dialog>
      )}
      {feedback && <Toast tone={feedback.error ? 'error' : 'success'} onClose={() => setFeedback(null)}>{feedback.message}</Toast>}
    </section>
  )
}
