import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { CalendarClock, ChevronRight, DatabaseBackup, FolderCog, History } from 'lucide-react'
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
  restore: { phase: 'VERIFYING' | 'RESTARTING' | 'FAILED'; backup: string; message: string; done: number; total: number } | null
  lastRestore: { backup: string; at: string; succeeded: boolean; message: string } | null
  schedule: { enabled: boolean; cron: string | null; keep: number | null; nextRun: string | null; timeZone: string } | null
}

const when = (iso: string) => new Date(iso).toLocaleString()

const reloadPage = () => window.location.reload()

export function Backups({ refreshSession, reload = reloadPage }: { refreshSession: () => Promise<void>; reload?: () => void }) {
  const [status, setStatus] = useState<Status | null>(null)
  const [error, setError] = useState('')
  const [editing, setEditing] = useState<'folder' | 'schedule' | BackupInfo | null>(null)
  const phase = useRef<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [feedback, setFeedback] = useState<{ message: string; error: boolean } | null>(null)

  const load = useCallback(async () => {
    try {
      const response = await fetch(`${api}/admin/backups`)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const next = await response.json() as Status
      // Meshary stops itself to apply a restore; when it answers again, load the page afresh.
      const restarted = phase.current === 'RESTARTING' && next.restore?.phase !== 'RESTARTING'
      phase.current = next.restore?.phase ?? null
      setStatus(next)
      setError('')
      if (restarted) reload()
    } catch (failure) {
      if (phase.current !== 'RESTARTING') setError(failure instanceof Error ? failure.message : 'Could not load the backup status.')
    }
  }, [refreshSession, reload])

  useEffect(() => { void load() }, [load])
  // While a backup or restore is in progress, look again every few seconds until the server says it has finished.
  const restorePhase = status?.restore?.phase
  const active = !!status?.running || restorePhase === 'VERIFYING' || restorePhase === 'RESTARTING'
  useEffect(() => {
    if (!active) return
    const timer = setInterval(() => void load(), 2000)
    return () => clearInterval(timer)
  }, [active, load])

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

  async function restore(event: FormEvent<HTMLFormElement>, backup: BackupInfo) {
    event.preventDefault()
    setBusy(true)
    try {
      const response = await write('POST', `/admin/backups/${backup.name}/restore`, new FormData(event.currentTarget))
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setEditing(null)
      await load()
    } catch (failure) {
      setFeedback({ message: failure instanceof Error ? failure.message : 'The request failed.', error: true })
    } finally {
      setBusy(false)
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
          {status.restore?.phase === 'VERIFYING' && (
            <p role="status" className="settings-hint">
              {status.restore.message}{status.restore.total > 0 && ` ${status.restore.done} of ${status.restore.total} files.`}
            </p>
          )}
          {status.restore?.phase === 'RESTARTING' && <p role="status" className="settings-hint">{status.restore.message}</p>}
          {status.restore?.phase === 'FAILED' && <p role="alert" className="settings-hint">{status.restore.message}</p>}
          {!status.restore && status.lastRestore && (
            <p role={status.lastRestore.succeeded ? 'status' : 'alert'} className="settings-hint">
              Last restore ({when(status.lastRestore.at)}): {status.lastRestore.message}
            </p>
          )}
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
                <li key={backup.name}>
                  <span>{when(backup.createdAt)}</span>
                  <span>{backup.files} files · {formatBytes(backup.bytes)}</span>
                  <button type="button" className="ghost" disabled={busy || active} onClick={() => setEditing(backup)}>
                    <History size={14} aria-hidden="true" />Restore…
                  </button>
                </li>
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
      {editing && typeof editing === 'object' && status && (
        <Dialog side title="Restore this backup?" onClose={() => setEditing(null)}>
          <form onSubmit={(event) => void restore(event, editing)}>
            <p>Backup from <strong>{when(editing.createdAt)}</strong>: {editing.files} files, {formatBytes(editing.bytes)}.</p>
            <ul className="settings-hint">
              <li>Meshary checks every file in the backup first. If anything is wrong, nothing changes.</li>
              <li>Then it stops. Docker starts it again by itself; otherwise start it again yourself.</li>
              <li>Everything added since this backup disappears from the library, and everyone is signed out.</li>
              <li>Your current database and thumbnails are kept in <code>restore-previous</code> inside the data folder; files are never deleted.</li>
            </ul>
            <label>Type RESTORE to confirm
              <input name="confirm" autoComplete="off" spellCheck={false} required pattern="RESTORE" />
            </label>
            <button disabled={busy} className="danger">Restore and restart</button>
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
