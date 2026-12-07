import { ChevronRight, Eraser, RefreshCw } from 'lucide-react'
import { useEffect, useState } from 'react'
import { api, requireSuccess, write } from '../../api/client'
import { Toast } from '../../components/Toast'
import { formatBytes } from './formatBytes'

type Overview = {
  databaseStatus: string
  usableDiskBytes: number | null
  filesDirectory: string
  library: {
    accounts: number
    models: number
    files: number
    logicalBytes: number
    storedOriginalBytes: number
    unavailableOriginals: number
  }
}

export function AdminOverview({ refreshSession }: { refreshSession: () => Promise<void> }) {
  const [overview, setOverview] = useState<Overview | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [cleaning, setCleaning] = useState(false)
  const [feedback, setFeedback] = useState<{ message: string; error: boolean } | null>(null)

  async function load(signal?: AbortSignal) {
    setLoading(true)
    setError('')
    try {
      const response = await fetch(`${api}/admin/overview`, { signal })
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setOverview(await response.json() as Overview)
    } catch (failure) {
      if (!signal?.aborted) {
        setOverview(null)
        setError(failure instanceof Error ? failure.message : 'Could not load the storage overview.')
      }
    } finally {
      if (!signal?.aborted) setLoading(false)
    }
  }

  async function cleanUp() {
    setCleaning(true)
    try {
      const response = await write('POST', '/admin/storage/cleanup')
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const { files, bytes, failures } = await response.json() as { files: number; bytes: number; failures: number }
      setFeedback({
        message: files === 0 && failures === 0 ? 'Nothing to clean up.' : `Removed ${files.toLocaleString()} unused ${files === 1 ? 'file' : 'files'}, freeing ${formatBytes(bytes)}.${failures > 0 ? ` ${failures} could not be removed; see the server log.` : ''}`,
        error: failures > 0,
      })
      await load()
    } catch (failure) {
      setFeedback({ message: failure instanceof Error ? failure.message : 'The cleanup failed.', error: true })
    } finally {
      setCleaning(false)
    }
  }

  useEffect(() => {
    const request = new AbortController()
    void load(request.signal)
    return () => request.abort()
  }, [])

  const library = overview?.library
  return (
    <section aria-labelledby="admin-overview-title" className="settings-section" id="settings-storage">
      <header className="settings-section-head">
        <div>
          <h2 id="admin-overview-title">Storage overview</h2>
          <p>How much this Meshary stores, and the space left on its disk. Cleaning up removes stored files that no model uses any more and were last used over an hour ago; it also runs daily.</p>
        </div>
      </header>
      {loading && <p role="status">Loading storage overview…</p>}
      {error && <p role="alert">{error}</p>}
      <div className="settings-panel">
        {overview && library && (
          <dl className="storage-overview">
            <dt>Database</dt><dd>{overview.databaseStatus === 'UP' ? 'Connected' : overview.databaseStatus}</dd>
            <dt>Usable disk space</dt><dd>{overview.usableDiskBytes === null ? 'Unavailable' : formatBytes(overview.usableDiskBytes)}</dd>
            <dt>Files location</dt><dd><code>{overview.filesDirectory}</code></dd>
            <dt>Accounts</dt><dd>{library.accounts.toLocaleString()}</dd>
            <dt>Models</dt><dd>{library.models.toLocaleString()}</dd>
            <dt>File references</dt><dd>{library.files.toLocaleString()}</dd>
            <dt>Referenced file bytes</dt><dd>{formatBytes(library.logicalBytes)}</dd>
            <dt>Stored original bytes</dt><dd>{formatBytes(library.storedOriginalBytes)}</dd>
            <dt>Unavailable originals</dt><dd>{library.unavailableOriginals.toLocaleString()}</dd>
          </dl>
        )}
        <button type="button" className="settings-action" disabled={cleaning} onClick={() => void cleanUp()}>
          <Eraser size={16} aria-hidden="true" />Clean up unused files<ChevronRight size={16} aria-hidden="true" className="chevron" />
        </button>
        <button type="button" className="settings-action" disabled={loading} onClick={() => void load()}>
          <RefreshCw size={16} aria-hidden="true" />{error ? 'Retry' : 'Refresh overview'}<ChevronRight size={16} aria-hidden="true" className="chevron" />
        </button>
      </div>
      {feedback && <Toast tone={feedback.error ? 'error' : 'success'} onClose={() => setFeedback(null)}>{feedback.message}</Toast>}
    </section>
  )
}
