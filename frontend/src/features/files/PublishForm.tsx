import { Toast } from '../../components/Toast'
import { useState } from 'react'
import { requireSuccess, write } from '../../api/client'
import { useConfirm } from '../../components/ConfirmDialog'

export const MAX_CHANGELOG = 1000

export function PublishForm({ modelId, draftId, disabled, hasFiles, published, refreshSession }: {
  modelId: string
  draftId: string
  disabled: boolean
  hasFiles: boolean
  published: () => void
  refreshSession: () => Promise<void>
}) {
  const [changelog, setChangelog] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const { confirm, dialog } = useConfirm()

  async function publish() {
    setError('')
    const confirmed = await confirm({
      title: 'Publish this revision?',
      message: 'Publishing freezes the current files as a numbered revision that can no longer be changed.',
      confirmLabel: 'Publish',
    })
    if (!confirmed) return
    setBusy(true)
    try {
      const fields = new FormData()
      fields.set('changelog', changelog)
      const response = await write('POST', `/models/${modelId}/drafts/${draftId}/publish`, fields)
      if (response.status === 401) return await refreshSession()
      await requireSuccess(response)
      published()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not publish the revision.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <form aria-label="Publish revision" onSubmit={(event) => { event.preventDefault(); void publish() }}>
      <label>Changelog (optional)
        <textarea value={changelog} maxLength={MAX_CHANGELOG} rows={2} disabled={disabled || busy}
          onChange={(event) => setChangelog(event.target.value)} />
      </label>
      <button type="submit" disabled={disabled || busy || !hasFiles}>Publish revision</button>
      {!hasFiles && <p>Add at least one file to publish.</p>}
      {busy && <p role="status">Publishing…</p>}
      {error && <Toast tone="error" onClose={() => setError('')}>{error}</Toast>}
      {dialog}
    </form>
  )
}
