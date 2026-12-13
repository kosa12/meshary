import { useEffect, useState, type ReactNode } from 'react'
import { requireSuccess } from '../../api/client'
import { formatBytes } from '../admin/formatBytes'
import type { DraftFile } from '../files/types'
import { changes, type Change } from './changes'

export function useList<T>(url?: string) {
  const [result, setResult] = useState<{ url: string; data?: T[]; error?: string }>()
  useEffect(() => {
    if (!url) return
    const controller = new AbortController()
    fetch(url, { signal: controller.signal }).then(async response => {
      await requireSuccess(response)
      const data = await response.json() as T[]
      if (!controller.signal.aborted) setResult({ url, data })
    }).catch(error => {
      if (!controller.signal.aborted) setResult({ url, error: error.message || 'Could not load revisions.' })
    })
    return () => controller.abort()
  }, [url])
  return result?.url === url ? result : undefined
}

export function FileChanges({ before, after, actions, download }: {
  before: DraftFile[]
  after: DraftFile[]
  download?: (change: Change) => string
  actions?: (change: Change) => ReactNode
}) {
  const rows = changes(before, after)
  const same = rows.filter(row => row.status === 'Unchanged')
  const changed = rows.filter(row => row.status !== 'Unchanged')
  const list = (items: Change[]) => <ul className="change-list">
    {items.map(row => <li key={row.path}>
      <div>
        {download ? <a className="file-path" href={download(row)} download>{row.path}</a>
          : <span className="file-path">{row.path}</span>}
        <small><strong data-change={row.status}>{download && row.status === 'Modified' ? 'Changed' : row.status}</strong> · {row.status === 'Modified' && row.before!.sizeBytes !== row.after!.sizeBytes && formatBytes(row.before!.sizeBytes) + ' → '}{formatBytes((row.after ?? row.before!).sizeBytes)}</small>
      </div>
      {actions?.(row)}
    </li>)}
  </ul>
  return <div className="file-changes">
    {changed.length ? list(changed) : <p role="status">No file changes.{!actions && ' Publishing will create a new revision with the same files as the original.'}</p>}
    {same.length > 0 && <details><summary>{same.length} unchanged</summary>{list(same)}</details>}
  </div>
}
