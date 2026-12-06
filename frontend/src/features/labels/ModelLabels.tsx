import { useEffect, useState, type FormEvent } from 'react'
import { requireSuccess, write } from '../../api/client'
import { fetchLabels, nameForm } from './api'
import { kindNames, kindTitles, type LabelKind, type LabelRef, type LabelSummary } from './types'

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
      setError(failure instanceof Error ? failure.message : `Could not load ${kindTitles[kind].toLowerCase()}.`))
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
    <fieldset disabled={busy} className="label-picker">
      <legend>{kindTitles[kind]}</legend>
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
        <label>New {kindNames[kind]}<input name="name" maxLength={50} required /></label>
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
      <div className="panel-foot"><button type="button" className="accent" onClick={close}>Done</button></div>
    </section>
  )
}
