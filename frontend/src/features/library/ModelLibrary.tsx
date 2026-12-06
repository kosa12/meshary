import { useEffect, useRef, useState, type FormEvent } from 'react'
import { api, requireSuccess, write } from '../../api/client'
import { DraftFiles } from '../files'
import { fetchLabels, LabelManager, ModelLabels, type LabelRef } from '../labels'
import { noFilters, queryString, type Filters } from './filters'
import { LibraryFilters } from './LibraryFilters'
import { ModelCard } from './ModelCard'
import { ModelForm } from './ModelForm'
import type { LibraryModel, ModelPage } from './types'

type Editor = { model?: LibraryModel }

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
  const [filters, setFilters] = useState<Filters>(noFilters)
  const applied = useRef('')
  const [collectionOptions, setCollectionOptions] = useState<LabelRef[]>([])
  const [tagOptions, setTagOptions] = useState<LabelRef[]>([])
  const [labelVersion, setLabelVersion] = useState(0)

  useEffect(() => {
    fetchLabels('collections').then(setCollectionOptions, () => setCollectionOptions([]))
    fetchLabels('tags').then(setTagOptions, () => setTagOptions([]))
  }, [labelVersion])

  function apply(next: Filters) {
    setFilters(next)
    applied.current = queryString(next)
    void load(0)
  }

  async function load(targetPage: number) {
    setLoading(true)
    setError('')
    try {
      const response = await fetch(`${api}/models?page=${targetPage}${applied.current ? `&${applied.current}` : ''}`)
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

  async function toggleFavorite(item: LibraryModel) {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      const response = await write(item.favorite ? 'DELETE' : 'PUT', `/models/${item.id}/favorite`)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      await load(page)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not save your change.')
    } finally {
      setBusy(false)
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
  const locked = busy || loading || editor !== null || openFiles !== null || openLabels !== null
  return (
    <section aria-labelledby="library-title">
      <h2 id="library-title">Your library</h2>
      {!editor && <button type="button" disabled={busy || loading || (openFiles !== null || openLabels !== null)} onClick={() => { setError(''); setNotice(''); setEditor({}) }}>New model</button>}
      {editor && <ModelForm model={model} busy={busy} onSubmit={save} onCancel={() => { setEditor(null); setError('') }} />}
      {!editor && <LibraryFilters filters={filters} search={search} active={applied.current !== ''} loading={loading}
        collections={collectionOptions} tags={tagOptions} onSearchChange={setSearch}
        onSearch={() => apply({ ...filters, q: search.trim() })} onApply={apply} />}
      {!editor && <LabelManager refreshSession={refreshSession} changed={() => { setLabelVersion((v) => v + 1); void load(page) }} />}
      {error && <p role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
      {loading && <p role="status">Loading models…</p>}
      {!loading && results === null && <button type="button" onClick={() => load(page)}>Retry library load</button>}
      {!loading && results?.items.length === 0 && <p>{applied.current ? 'No models match your search and filters.' : 'Your library is empty.'}</p>}
      {results?.items.map((item) => (
        <ModelCard key={item.id} item={item} disabled={locked} filesOpen={openFiles === item.id}
          onFiles={() => setOpenFiles(item.id)} onFavorite={() => void toggleFavorite(item)}
          onOrganize={() => setOpenLabels(item.id)} onEdit={() => edit(item.id)} onDelete={() => remove(item)}>
          {openLabels === item.id && <ModelLabels modelId={item.id} title={item.title} collections={item.collections}
            tags={item.tags} refreshSession={refreshSession} changed={() => { setLabelVersion((v) => v + 1); return reloadModel(item.id) }} close={() => setOpenLabels(null)} />}
          {item.draftId && openFiles === item.id && <DraftFiles modelId={item.id} draftId={item.draftId}
            refreshSession={refreshSession} close={() => { setOpenFiles(null); void load(page) }}
            thumbnailSaved={(version) => setResults((current) => current && {
              ...current,
              items: current.items.map((entry) => entry.id === item.id ? { ...entry, thumbnailUpdatedAt: version } : entry),
            })} />}
        </ModelCard>
      ))}
      {(page > 0 || results?.hasMore) && (
        <nav className="model-actions" aria-label="Library pages">
          <button type="button" disabled={locked || page === 0} onClick={() => load(page - 1)}>Previous</button>
          <button type="button" disabled={locked || !results?.hasMore} onClick={() => load(page + 1)}>Next</button>
        </nav>
      )}
    </section>
  )
}
