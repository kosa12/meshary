import { useEffect, useState, type FormEvent } from 'react'
import { requireSuccess, write } from '../../api/client'
import { useConfirm } from '../../components/ConfirmDialog'
import { fetchLabels, nameForm } from './api'
import { kindNames, kindTitles, type LabelKind, type LabelSummary } from './types'

function KindManager({ kind, refreshSession, changed }: { kind: LabelKind; refreshSession: () => Promise<void>; changed: () => void }) {
  const [items, setItems] = useState<LabelSummary[] | null>(null)
  const [editing, setEditing] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const { confirm, dialog } = useConfirm()

  async function load() {
    try {
      setItems(await fetchLabels(kind))
      setError('')
    } catch (failure) {
      setItems(null)
      setError(failure instanceof Error ? failure.message : `Could not load ${kindTitles[kind].toLowerCase()}.`)
    }
  }

  useEffect(() => { void load() }, [])

  async function change(method: 'POST' | 'PUT' | 'DELETE', path: string, fields?: FormData) {
    setBusy(true)
    setError('')
    try {
      const response = await write(method, path, fields)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setEditing(null)
      await load()
      changed()
      return true
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not save your change.')
    } finally {
      setBusy(false)
    }
  }

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const name = String(new FormData(form).get('name') ?? '')
    if (await change('POST', `/${kind}`, nameForm(name))) form.reset()
  }

  async function rename(event: FormEvent<HTMLFormElement>, id: string) {
    event.preventDefault()
    await change('PUT', `/${kind}/${id}`, nameForm(String(new FormData(event.currentTarget).get('name') ?? '')))
  }

  return (
    <section aria-label={kindTitles[kind]}>
      {dialog}
      <h4>{kindTitles[kind]}</h4>
      {error && <p role="alert">{error}</p>}
      {items === null && !error && <p role="status">Loading {kindTitles[kind].toLowerCase()}…</p>}
      {items?.length === 0 && <p>No {kindTitles[kind].toLowerCase()} yet.</p>}
      {items && items.length > 0 && <ul>
        {items.map((item) => (
          <li key={item.id}>
            {editing === item.id ? (
              <form onSubmit={(event) => void rename(event, item.id)}>
                <label>New name<input name="name" defaultValue={item.name} maxLength={50} required /></label>
                <button type="submit" disabled={busy}>Save</button>
                <button type="button" disabled={busy} onClick={() => setEditing(null)}>Cancel</button>
              </form>
            ) : (
              <>
                <span>{item.name}</span> <small>{item.modelCount} {item.modelCount === 1 ? 'model' : 'models'}</small>{' '}
                <button type="button" disabled={busy} aria-label={`Rename ${item.name}`} onClick={() => setEditing(item.id)}>Rename</button>{' '}
                <button type="button" disabled={busy} aria-label={`Delete ${item.name}`} onClick={async () => {
                  const confirmed = await confirm({
                    title: `Delete the ${kindNames[kind]} “${item.name}”?`,
                    message: 'Models that use it are kept; only the label is removed.',
                    confirmLabel: `Delete ${kindNames[kind]}`,
                  })
                  if (confirmed) void change('DELETE', `/${kind}/${item.id}`)
                }}>Delete</button>
              </>
            )}
          </li>
        ))}
      </ul>}
      <form onSubmit={(event) => void create(event)}>
        <label>New {kindNames[kind]}<input name="name" maxLength={50} required /></label>
        <button type="submit" disabled={busy}>Add {kindNames[kind]}</button>
      </form>
    </section>
  )
}

export function LabelManager({ refreshSession, changed }: { refreshSession: () => Promise<void>; changed: () => void }) {
  return (
    <details>
      <summary>Manage collections and tags</summary>
      <KindManager kind="collections" refreshSession={refreshSession} changed={changed} />
      <KindManager kind="tags" refreshSession={refreshSession} changed={changed} />
    </details>
  )
}
