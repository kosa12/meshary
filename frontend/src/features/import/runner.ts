import { api, requireSuccess, write } from '../../api/client'
import { upload } from '../files'
import { ensureThumbnail } from '../thumbnails'
import type { PlannedGroup } from './grouping'

export type FileStatus = 'pending' | 'sending' | 'done' | 'failed' | 'cancelled'
export type GroupStatus = 'pending' | 'running' | 'finished' | 'done' | 'partial' | 'failed' | 'cancelled'

export type FileRun = { id: string; file: File; path: string; status: FileStatus; detail?: string }
export type GroupRun = {
  key: string
  title: string
  files: FileRun[]
  status: GroupStatus
  modelId?: string
  draftId?: string
  error?: string
}

export function startRun(groups: PlannedGroup[]): GroupRun[] {
  return groups.map((group) => ({
    key: group.key,
    title: group.title,
    status: 'pending',
    files: group.files.filter((file) => file.supported).map((file) => ({ id: file.id, file: file.file, path: file.path, status: 'pending' })),
  }))
}

/** Groups and files that still need work; finished files are never sent again. */
export function retryable(groups: GroupRun[]): GroupRun[] {
  return groups.map((group) => summarize(group) === 'done' ? group : {
    ...group,
    status: 'pending',
    error: undefined,
    files: group.files.map((file) => file.status === 'done' ? file : { ...file, status: 'pending', detail: undefined }),
  })
}

export class SessionExpired extends Error {}

type Change = (key: string, patch: Partial<GroupRun>) => void
type FileChange = (key: string, fileId: string, patch: Partial<FileRun>) => void

/**
 * Imports one group: creates (or re-finds, through the import key) its model, then uploads each file that is not
 * done yet with its own stable id, so a retry cannot duplicate a file the server already holds.
 */
export async function runGroup(group: GroupRun, change: Change, changeFile: FileChange, signal: AbortSignal) {
  change(group.key, { status: 'running', error: undefined })
  let { modelId, draftId } = group
  if (!modelId || !draftId) {
    try {
      const fields = new FormData()
      fields.set('title', group.title)
      fields.set('importKey', group.key)
      const response = await write('POST', '/models', fields)
      if (response.status === 401) throw new SessionExpired()
      await requireSuccess(response)
      const created = await response.json() as { id: string; draftId: string | null }
      if (!created.draftId) throw new Error('The model has no draft to receive files.')
      modelId = created.id
      draftId = created.draftId
      change(group.key, { modelId, draftId })
    } catch (failure) {
      if (failure instanceof SessionExpired) throw failure
      change(group.key, { status: 'failed', error: failure instanceof Error ? failure.message : 'Could not create the model.' })
      return
    }
  }

  const base = `${api}/models/${modelId}/drafts/${draftId}/files`
  for (const file of group.files) {
    if (file.status === 'done') continue
    if (signal.aborted) {
      changeFile(group.key, file.id, { status: 'cancelled' })
      continue
    }
    changeFile(group.key, file.id, { status: 'sending', detail: undefined })
    try {
      await upload(base, { id: file.id, file: file.file, path: file.path }, signal, () => {})
      changeFile(group.key, file.id, { status: 'done' })
    } catch (failure) {
      changeFile(group.key, file.id, {
        status: signal.aborted ? 'cancelled' : 'failed',
        detail: failure instanceof Error ? failure.message : 'Upload failed. Try again.',
      })
    }
  }
  // Best effort; a thumbnail the user already has is kept, and failures are silent.
  if (!signal.aborted && group.files.some((file) => file.status !== 'failed')) await ensureThumbnail(modelId, draftId, { signal })
  change(group.key, { status: 'finished' })
}

/** The outcome to show for a group: finished groups are judged by what happened to their files. */
export function summarize(group: GroupRun): GroupStatus {
  if (group.status !== 'finished') return group.status
  const done = group.files.filter((file) => file.status === 'done').length
  if (done === group.files.length) return 'done'
  if (group.files.some((file) => file.status === 'cancelled') && !group.files.some((file) => file.status === 'failed')) return 'cancelled'
  return done > 0 ? 'partial' : 'failed'
}
