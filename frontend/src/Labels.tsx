import { useEffect, useState, type FormEvent } from 'react'
import { api, requireSuccess, write } from './authApi'

export type LabelKind = 'collections' | 'tags'
export type LabelRef = { id: string; name: string }
export type LabelSummary = LabelRef & { modelCount: number }

const titles = { collections: 'Collections', tags: 'Tags' } as const
const singular = { collections: 'collection', tags: 'tag' } as const

async function fetchLabels(kind: LabelKind) {
  const response = await fetch(`${api}/${kind}`)
  await requireSuccess(response)
  return await response.json() as LabelSummary[]
}

function nameForm(name: string) {
  const fields = new FormData()
  fields.set('name', name)
  return fields
}

export function LabelChips({ collections, tags }: { collections: LabelRef[]; tags: LabelRef[] }) {
  if (collections.length === 0 && tags.length === 0) return null
  return (
    <div className="label-chips">
      {collections.length > 0 && <ul aria-label="Collections">{collections.map((item) => <li key={item.id}>{item.name}</li>)}</ul>}
      {tags.length > 0 && <ul aria-label="Tags">{tags.map((item) => <li key={item.id} className="tag">#{item.name}</li>)}</ul>}
    </div>
  )
}

function KindManager({ kind, refreshSession, changed }: { kind: LabelKind; refreshSession: () => Promise<void>; changed: () => void }) {
  const [items, setItems] = useState<LabelSummary[] | null>(null)
  const [editing, setEditing] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function load() {
    try {
      setItems(await fetchLabels(kind))
      setError('')
    } catch (failure) {
      setItems(null)
      setError(failure instanceof Error ? failure.message : `Could not load ${titles[kind].toLowerCase()}.`)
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
    <section aria-label={titles[kind]}>
      <h4>{titles[kind]}</h4>
      {error && <p role="alert">{error}</p>}
      {items === null && !error && <p role="status">Loading {titles[kind].toLowerCase()}…</p>}
      {items?.length === 0 && <p>No {titles[kind].toLowerCase()} yet.</p>}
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
                <button type="button" disabled={busy} aria-label={`Delete ${item.name}`} onClick={() => {
                  if (window.confirm(`Delete the ${singular[kind]} “${item.name}”? Models are kept.`)) void change('DELETE', `/${kind}/${item.id}`)
                }}>Delete</button>
              </>
            )}
          </li>
        ))}
      </ul>}
      <form onSubmit={(event) => void create(event)}>
        <label>New {singular[kind]}<input name="name" maxLength={50} required /></label>
        <button type="submit" disabled={busy}>Add {singular[kind]}</button>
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

function ModelKind({ kind, modelId, selected, refreshSession, changed }: {
  kind: LabelKind
  modelId: string
  selected: LabelRef[]
  refreshSession: () => Promise<void>
  changed: () => Promise<void>
}) {
  const [items, setItems] = useState<LabelSummary[] | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const chosen = new Set(selected.map((item) => item.id))

  useEffect(() => {
    fetchLabels(kind).then(setItems, (failure: unknown) =>
      setError(failure instanceof Error ? failure.message : `Could not load ${titles[kind].toLowerCase()}.`))
  }, [kind])

  async function run(action: () => Promise<Response>) {
    setBusy(true)
    setError('')
    try {
      const response = await action()
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      await changed()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not save your change.')
    } finally {
      setBusy(false)
    }
  }

  async function createAndAssign(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    setBusy(true)
    setError('')
    try {
      const created = await write('POST', `/${kind}`, nameForm(String(new FormData(form).get('name') ?? '')))
      if (created.status === 401) return refreshSession()
      await requireSuccess(created)
      const { id } = await created.json() as LabelRef
      const assigned = await write('PUT', `/models/${modelId}/${kind}/${id}`)
      await requireSuccess(assigned)
      form.reset()
      setItems(await fetchLabels(kind))
      await changed()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not save your change.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <fieldset disabled={busy}>
      <legend>{titles[kind]}</legend>
      {error && <p role="alert">{error}</p>}
      {items === null && !error && <p role="status">Loading…</p>}
      {items?.length === 0 && <p>None yet. Add one below.</p>}
      {items?.map((item) => (
        <label key={item.id} className="check">
          <input type="checkbox" checked={chosen.has(item.id)} onChange={(event) => void run(() =>
            write(event.target.checked ? 'PUT' : 'DELETE', `/models/${modelId}/${kind}/${item.id}`))} /> {item.name}
        </label>
      ))}
      <form onSubmit={(event) => void createAndAssign(event)}>
        <label>New {singular[kind]}<input name="name" maxLength={50} required /></label>
        <button type="submit">Add and assign</button>
      </form>
    </fieldset>
  )
}

export function ModelLabels({ modelId, title, collections, tags, refreshSession, changed, close }: {
  modelId: string
  title: string
  collections: LabelRef[]
  tags: LabelRef[]
  refreshSession: () => Promise<void>
  changed: () => Promise<void>
  close: () => void
}) {
  return (
    <section aria-label={`Organize ${title}`}>
      <ModelKind kind="collections" modelId={modelId} selected={collections} refreshSession={refreshSession} changed={changed} />
      <ModelKind kind="tags" modelId={modelId} selected={tags} refreshSession={refreshSession} changed={changed} />
      <button type="button" onClick={close}>Done</button>
    </section>
  )
}
