import { useEffect, useRef, useState, type FormEvent } from 'react'
import { api, requireSuccess, write } from './authApi'
import { LabelChips, LabelManager, ModelLabels, type LabelRef } from './Labels'
import { DraftFiles } from './DraftFiles'

type LibraryModel = {
  id: string
  title: string
  description: string | null
  author: string | null
  sourceUrl: string | null
  license: string | null
  updatedAt: number
  draftId: string | null
  thumbnailUpdatedAt: number | null
  collections: LabelRef[]
  tags: LabelRef[]
}

type ModelPage = { items: LibraryModel[]; hasMore: boolean }
type Editor = { model?: LibraryModel }

function ModelThumbnail({ model }: { model: LibraryModel }) {
  const [failedVersion, setFailedVersion] = useState<number | null>(null)
  const version = model.thumbnailUpdatedAt
  if (version === null || version === failedVersion) {
    return <span className="model-thumbnail placeholder">No thumbnail</span>
  }
  return <img className="model-thumbnail" alt="" width={96} height={96} loading="lazy"
    src={`${api}/models/${model.id}/thumbnail?v=${version}`} onError={() => setFailedVersion(version)} />
}

export function ModelLibrary({ refreshSession }: { refreshSession: () => Promise<void> }) {
  const [results, setResults] = useState<ModelPage | null>(null)
  const [page, setPage] = useState(0)
  const [editor, setEditor] = useState<Editor | null>(null)
  const [openFiles, setOpenFiles] = useState<string | null>(null)
  const [openLabels, setOpenLabels] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [search, setSearch] = useState('')
  const applied = useRef('')

  async function load(targetPage: number) {
    setLoading(true)
    setError('')
    try {
      const response = await fetch(`${api}/models?page=${targetPage}${applied.current ? `&q=${encodeURIComponent(applied.current)}` : ''}`)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const data = await response.json() as ModelPage
      if (data.items.length === 0 && targetPage > 0) {
        await load(0)
      } else {
        setResults(data)
        setPage(targetPage)
      }
    } catch (failure) {
      setResults(null)
      setError(failure instanceof Error ? failure.message : 'Could not load the library.')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => { void load(0) }, [])

  async function edit(id: string) {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      const response = await fetch(`${api}/models/${id}`)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setEditor({ model: await response.json() as LibraryModel })
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not open the model.')
    } finally {
      setBusy(false)
    }
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const model = editor?.model
    await change(model ? 'PUT' : 'POST', model ? `/models/${model.id}` : '/models',
      model ? 'Model updated.' : 'Model created with an initial draft.', new FormData(event.currentTarget))
  }

  async function remove(model: LibraryModel) {
    if (window.confirm(`Delete “${model.title}” and its draft?`)) {
      await change('DELETE', `/models/${model.id}`, 'Model deleted.')
    }
  }

  async function change(method: 'POST' | 'PUT' | 'DELETE', path: string, message: string, fields?: FormData) {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      const response = await write(method, path, fields)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setNotice(message)
      setEditor(null)
      await load(method === 'DELETE' ? page : 0)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not save your change.')
    } finally {
      setBusy(false)
    }
  }

  async function reloadModel(id: string) {
    const response = await fetch(`${api}/models/${id}`)
    if (response.status === 401) return refreshSession()
    await requireSuccess(response)
    const updated = await response.json() as LibraryModel
    setResults((current) => current && { ...current, items: current.items.map((entry) => entry.id === id ? updated : entry) })
  }

  const model = editor?.model
  return (
    <section aria-labelledby="library-title">
      <h2 id="library-title">Your library</h2>
      {!editor && <button type="button" disabled={busy || loading || (openFiles !== null || openLabels !== null)} onClick={() => { setError(''); setNotice(''); setEditor({}) }}>New model</button>}
      {editor && (
        <form key={model?.id ?? 'new-model'} onSubmit={save}>
          <h3>{model ? 'Edit model' : 'New model'}</h3>
          <label>Title<input name="title" maxLength={120} defaultValue={model?.title} required /></label>
          <label>Description<textarea name="description" maxLength={4000} defaultValue={model?.description ?? ''} rows={3} /></label>
          <label>Author<input name="author" maxLength={120} defaultValue={model?.author ?? ''} /></label>
          <label>Source URL<input name="sourceUrl" type="url" maxLength={2048} defaultValue={model?.sourceUrl ?? ''} /></label>
          <label>License<input name="license" maxLength={120} defaultValue={model?.license ?? ''} /></label>
          <div className="model-actions">
            <button type="submit" disabled={busy}>Save model</button>
            <button type="button" disabled={busy} onClick={() => { setEditor(null); setError('') }}>Cancel</button>
          </div>
        </form>
      )}
      {!editor && <form role="search" onSubmit={(event) => { event.preventDefault(); applied.current = search.trim(); void load(0) }}>
        <label>Search models<input type="search" value={search} maxLength={200} onChange={(event) => setSearch(event.target.value)} /></label>
        <button type="submit" disabled={loading}>Search</button>
        {applied.current && <button type="button" disabled={loading} onClick={() => { applied.current = ''; setSearch(''); void load(0) }}>Clear search</button>}
      </form>}
      {!editor && <LabelManager refreshSession={refreshSession} changed={() => void load(page)} />}
      {error && <p role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
      {loading && <p role="status">Loading models…</p>}
      {!loading && results === null && <button type="button" onClick={() => load(page)}>Retry library load</button>}
      {!loading && results?.items.length === 0 && <p>{applied.current ? `No models match “${applied.current}”.` : 'Your library is empty.'}</p>}
      {results?.items.map((item) => (
        <article className="model" key={item.id}>
          <div className="model-heading">
            <ModelThumbnail model={item} />
            <h3>{item.title}</h3>
          </div>
          {item.draftId && <p>Draft</p>}
          <LabelChips collections={item.collections} tags={item.tags} />
          {item.description && <p className="model-description">{item.description}</p>}
          {item.author && <p>Author: {item.author}</p>}
          {item.license && <p>License: {item.license}</p>}
          {item.sourceUrl && <p><a href={item.sourceUrl} target="_blank" rel="noreferrer">Original source</a></p>}
          <p>Updated <time dateTime={new Date(item.updatedAt).toISOString()}>{new Date(item.updatedAt).toLocaleDateString()}</time></p>
          <div className="model-actions">
            {item.draftId && openFiles !== item.id && <button type="button" disabled={busy || loading || editor !== null || (openFiles !== null || openLabels !== null)}
              onClick={() => setOpenFiles(item.id)} aria-label={`Files for ${item.title}`}>Files</button>}
            <button type="button" disabled={busy || loading || editor !== null || (openFiles !== null || openLabels !== null)}
              onClick={() => setOpenLabels(item.id)} aria-label={`Organize ${item.title}`}>Organize</button>
            <button type="button" disabled={busy || loading || editor !== null || (openFiles !== null || openLabels !== null)} onClick={() => edit(item.id)} aria-label={`Edit ${item.title}`}>Edit</button>
            <button type="button" disabled={busy || loading || editor !== null || (openFiles !== null || openLabels !== null)} onClick={() => remove(item)} aria-label={`Delete ${item.title}`}>Delete</button>
          </div>
          {openLabels === item.id && <ModelLabels modelId={item.id} title={item.title} collections={item.collections}
            tags={item.tags} refreshSession={refreshSession} changed={() => reloadModel(item.id)} close={() => setOpenLabels(null)} />}
          {item.draftId && openFiles === item.id && <DraftFiles modelId={item.id} draftId={item.draftId}
            refreshSession={refreshSession} close={() => { setOpenFiles(null); void load(page) }}
            thumbnailSaved={(version) => setResults((current) => current && {
              ...current,
              items: current.items.map((model) => model.id === item.id ? { ...model, thumbnailUpdatedAt: version } : model),
            })} />}
        </article>
      ))}
      {(page > 0 || results?.hasMore) && (
        <nav className="model-actions" aria-label="Library pages">
          <button type="button" disabled={busy || loading || editor !== null || (openFiles !== null || openLabels !== null) || page === 0} onClick={() => load(page - 1)}>Previous</button>
          <button type="button" disabled={busy || loading || editor !== null || (openFiles !== null || openLabels !== null) || !results?.hasMore} onClick={() => load(page + 1)}>Next</button>
        </nav>
      )}
    </section>
  )
}
