import { useEffect, useState } from 'react'
import { api, requireSuccess } from './authApi'

type Overview = {
  version: string
  databaseStatus: string
  usableDiskBytes: number | null
  library: {
    accounts: number
    models: number
    files: number
    logicalBytes: number
    storedOriginalBytes: number
    unavailableOriginals: number
  }
}

function formatBytes(bytes: number) {
  const units = ['B', 'KiB', 'MiB', 'GiB', 'TiB', 'PiB']
  let unit = 0
  while (bytes >= 1024 && unit < units.length - 1) {
    bytes /= 1024
    unit++
  }
  return `${bytes.toLocaleString(undefined, { maximumFractionDigits: 1 })} ${units[unit]}`
}

export function AdminOverview({ refreshSession }: { refreshSession: () => Promise<void> }) {
  const [overview, setOverview] = useState<Overview | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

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

  useEffect(() => {
    const request = new AbortController()
    void load(request.signal)
    return () => request.abort()
  }, [])

  const library = overview?.library
  return (
    <section aria-labelledby="admin-overview-title">
      <h2 id="admin-overview-title">Storage overview</h2>
      {loading && <p role="status">Loading storage overview…</p>}
      {error && <p role="alert">{error}</p>}
      {overview && library && (
        <dl className="storage-overview">
          <dt>Printory version</dt><dd>{overview.version}</dd>
          <dt>Database</dt><dd>{overview.databaseStatus === 'UP' ? 'Connected' : overview.databaseStatus}</dd>
          <dt>Usable disk space</dt><dd>{overview.usableDiskBytes === null ? 'Unavailable' : formatBytes(overview.usableDiskBytes)}</dd>
          <dt>Accounts</dt><dd>{library.accounts.toLocaleString()}</dd>
          <dt>Models</dt><dd>{library.models.toLocaleString()}</dd>
          <dt>File references</dt><dd>{library.files.toLocaleString()}</dd>
          <dt>Referenced file bytes</dt><dd>{formatBytes(library.logicalBytes)}</dd>
          <dt>Stored original bytes</dt><dd>{formatBytes(library.storedOriginalBytes)}</dd>
          <dt>Unavailable originals</dt><dd>{library.unavailableOriginals.toLocaleString()}</dd>
        </dl>
      )}
      <button type="button" disabled={loading} onClick={() => void load()}>{error ? 'Retry' : 'Refresh overview'}</button>
    </section>
  )
}
