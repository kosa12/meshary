import type { FormEvent } from 'react'
import type { LibraryModel } from './types'

export function ModelForm({ model, busy, onSubmit, onCancel }: {
  model?: LibraryModel
  busy: boolean
  onSubmit: (event: FormEvent<HTMLFormElement>) => void
  onCancel: () => void
}) {
  return (
    <form key={model?.id ?? 'new-model'} onSubmit={onSubmit}>
      <h3>{model ? 'Edit model' : 'New model'}</h3>
      <label>Title<input name="title" maxLength={120} defaultValue={model?.title} required /></label>
      <label>Description<textarea name="description" maxLength={4000} defaultValue={model?.description ?? ''} rows={3} /></label>
      <label>Author<input name="author" maxLength={120} defaultValue={model?.author ?? ''} /></label>
      <label>Source URL<input name="sourceUrl" type="url" maxLength={2048} defaultValue={model?.sourceUrl ?? ''} /></label>
      <label>License<input name="license" maxLength={120} defaultValue={model?.license ?? ''} /></label>
      <div className="model-actions">
        <button type="submit" disabled={busy}>Save model</button>
        <button type="button" disabled={busy} onClick={onCancel}>Cancel</button>
      </div>
    </form>
  )
}
