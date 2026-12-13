import { Dialog } from '../../components/Dialog'
import { Toast } from '../../components/Toast'
import { createPortal } from 'react-dom'
import { Boxes, Plus, Settings2, Upload } from 'lucide-react'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { api, requireSuccess, write } from '../../api/client'
import { hrefWith, setUrl, useUrl } from '../../lib/url'
import { uuidV7 } from '../../lib/uuidV7'
import { upload } from '../files'
import type { PendingFile, UploadItem } from '../files/types'
import { ensureThumbnail } from '../thumbnails'
import { useConfirm } from '../../components/ConfirmDialog'
import { RevisionHistory, RevisionPreview } from '../revisions'
import { DraftFiles } from '../files'
import { ImportPanel } from '../import'
import { fetchLabels, LabelManager, ModelLabels, type LabelSummary } from '../labels'
import { CollectionNav } from './CollectionNav'
import { filterParams, filtersFrom, queryString, type Filters } from './filters'
import { BulkBar, type BulkAction } from './BulkBar'
import { LibraryFilters } from './LibraryFilters'
import { ModelCard } from './ModelCard'
import { ModelForm } from './ModelForm'
import type { LibraryModel, ModelPage } from './types'

type Editor = { model?: LibraryModel }
/** The panel open under a model card; preview opens the draft's files with the viewer when the model has a draft. */
type Panel = 'files' | 'preview' | 'history' | 'organize'
const PANELS: readonly string[] = ['files', 'preview', 'history', 'organize'] satisfies Panel[]

/** The page number in the address counts from 1 and is left out for the first page. */
const pageFrom = (params: URLSearchParams) => Math.max(Number.parseInt(params.get('page') ?? '', 10) || 1, 1) - 1

export function ModelLibrary({ refreshSession, collectionsSlot }: {
  refreshSession: () => Promise<void>
  /** When given, collections are listed there (the sidebar) instead of in the filter row. */
  collectionsSlot?: HTMLElement | null
}) {
  // Filters, page and the open model live in the address, so refresh, Back and links keep them.
  const params = useUrl()
  const filters = filtersFrom(params)
  const query = queryString(filters)
  const page = pageFrom(params)
  const openId = params.get('model')
  const panel = openId && PANELS.includes(params.get('panel') ?? '') ? params.get('panel') as Panel : null
  const panelFor = (id: string) => openId === id ? panel : null
  const show = (id: string | null, next?: Panel) => setUrl({ model: id, panel: id ? next ?? null : null })
  const [results, setResults] = useState<ModelPage | null>(null)
  // A linked model that is not on the listed page is shown on its own above it.
  const [linked, setLinked] = useState<LibraryModel | null>(null)
  const [editor, setEditor] = useState<Editor | null>(null)
  const [managing, setManaging] = useState(false)
  const [busy, setBusy] = useState(false)
  const [uploads, setUploads] = useState<UploadItem[]>([])
  // Transfer failed uploads to the new draft, then release the editor's file references.
  useEffect(() => {
    if (!editor && !busy && uploads.length) setUploads([])
  }, [editor, busy, uploads.length])
  const uploadAbort = useRef<AbortController | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const loaded = useRef<string | null>(null)
  const latest = useRef(0)
  const [collectionOptions, setCollectionOptions] = useState<LabelSummary[]>([])
  const [tagOptions, setTagOptions] = useState<LabelSummary[]>([])
  const [labelVersion, setLabelVersion] = useState(0)
  const [importing, setImporting] = useState(false)
  const [selected, setSelected] = useState<Set<string>>(new Set())
  const { confirm, dialog } = useConfirm()

  useEffect(() => {
    fetchLabels('collections').then(setCollectionOptions, () => setCollectionOptions([]))
    fetchLabels('tags').then(setTagOptions, () => setTagOptions([]))
  }, [labelVersion])

  function apply(next: Filters) {
    setUrl({ ...filterParams(next), page: null })
  }

  /** Loads a page with the filters in the address, and writes the page shown back into it. */
  async function load(targetPage: number) {
    const current = queryString(filtersFrom(new URLSearchParams(window.location.search)))
    loaded.current = `${current}|${targetPage}`
    const run = ++latest.current
    setLoading(true)
    setError('')
    try {
      const response = await fetch(`${api}/models?page=${targetPage}${current ? `&${current}` : ''}`)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const data = await response.json() as ModelPage
      // Back and Forward can start a newer load before this one answers.
      if (run !== latest.current) return
      if (data.items.length === 0 && targetPage > 0) {
        await load(0)
      } else {
        setResults(data)
        setUrl({ page: targetPage > 0 ? String(targetPage + 1) : null }, true)
        loaded.current = `${current}|${targetPage}`
        setSelected((current) => new Set(data.items.filter((item) => current.has(item.id)).map((item) => item.id)))
      }
    } catch (failure) {
      setResults(null)
      setError(failure instanceof Error ? failure.message : 'Could not load the library.')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    if (loaded.current !== `${query}|${page}`) void load(page)
  }, [query, page])

  useEffect(() => {
    if (!openId || results === null || results.items.some((item) => item.id === openId) || linked?.id === openId) return
    let cancelled = false
    fetch(`${api}/models/${openId}`).then(async (response) => {
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const found = await response.json() as LibraryModel
      if (!cancelled) setLinked(found)
    }).catch(() => {
      if (cancelled) return
      setError('That model could not be found. It may have been deleted.')
      setUrl({ model: null, panel: null }, true)
    })
    return () => { cancelled = true }
  }, [openId, results])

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

  /** Creates the model, then sends the chosen files into its first draft; a failed file leaves the model and its draft in place. */
  async function createWithFiles(fields: FormData, files: PendingFile[]) {
    setBusy(true)
    setError('')
    setNotice('')
    const abort = new AbortController()
    uploadAbort.current = abort
    try {
      fields.set('importKey', uuidV7())
      const response = await write('POST', '/models', fields)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const created = await response.json() as LibraryModel
      if (!created.draftId) throw new Error('The model has no draft to receive files.')
      const base = `${api}/models/${created.id}/drafts/${created.draftId}/files`
      setUploads(files.map((file) => ({ ...file, status: 'waiting', percent: null })))
      const patch = (id: string, change: Partial<UploadItem>) => setUploads((current) => current.map((item) => item.id === id ? { ...item, ...change } : item))
      let failed = 0
      for (const file of files) {
        patch(file.id, { status: 'sending' })
        try {
          await upload(base, file, abort.signal, (percent) => patch(file.id, { percent }))
          patch(file.id, { status: 'complete' })
        } catch (failure) {
          failed++
          patch(file.id, { status: abort.signal.aborted ? 'cancelled' : 'failed', detail: failure instanceof Error ? failure.message : 'Upload failed. Try again.' })
        }
      }
      if (failed < files.length) await ensureThumbnail(created.id, created.draftId, { signal: abort.signal })
      await load(0)
      setLinked(created)
      setEditor(null)
      show(created.id, 'files')
      if (failed > 0) setError(`Model created, but ${failed} of ${files.length} files did not upload. Check the upload list before publishing.`)
      else if (!files.length) setNotice('Model created with an initial draft.')
      else setNotice(`Model created with ${files.length} ${files.length === 1 ? 'file' : 'files'}.`)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not save your change.')
    } finally {
      uploadAbort.current = null
      setBusy(false)
    }
  }

  async function save(event: FormEvent<HTMLFormElement>, files: PendingFile[] = []) {
    event.preventDefault()
    const model = editor?.model
    if (!model) return createWithFiles(new FormData(event.currentTarget), files)
    await change('PUT', `/models/${model.id}`, 'Model updated.', new FormData(event.currentTarget))
  }

  async function remove(model: LibraryModel) {
    const confirmed = await confirm({
      title: `Delete “${model.title}”?`,
      message: 'The model and its draft will be permanently deleted. This cannot be undone.',
      confirmLabel: 'Delete model',
    })
    if (confirmed) {
      await change('DELETE', `/models/${model.id}`, 'Model deleted.')
    }
  }

  async function startDraft(item: LibraryModel, revision?: string) {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      const fields = new FormData()
      if (revision) fields.set('revision', revision)
      const response = await write('POST', `/models/${item.id}/drafts`, fields)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const draft = await response.json() as { id: string; baseRevisionId: string }
      patchModel(item.id, current => ({ ...current, draftId: draft.id, draftBaseId: draft.baseRevisionId }))
      show(item.id, 'files')
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not start a new draft.')
    } finally {
      setBusy(false)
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

  async function change(method: 'PUT' | 'DELETE', path: string, message: string, fields?: FormData) {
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

  async function bulk(action: BulkAction, label: string) {
    const ids = [...selected]
    if (action === 'DELETE') {
      const noun = ids.length === 1 ? 'model' : 'models'
      const confirmed = await confirm({
        title: `Delete ${ids.length} ${noun}?`,
        message: `${ids.length === 1 ? 'This model and its draft' : `These ${ids.length} models and their drafts`} will be permanently deleted. This cannot be undone.`,
        confirmLabel: `Delete ${ids.length} ${noun}`,
      })
      if (!confirmed) return
    }
    setBusy(true)
    setError('')
    setNotice('')
    try {
      const fields = new FormData()
      fields.set('action', action)
      ids.forEach((id) => fields.append('ids', id))
      if (label) fields.set('label', label)
      const response = await write('POST', '/models/bulk', fields)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      const result = await response.json() as { succeeded: number; failed: number; results: Array<{ id: string; ok: boolean }> }
      setSelected(new Set(result.results.filter((item) => !item.ok).map((item) => item.id)))
      setLabelVersion((v) => v + 1)
      await load(page)
      const done = `${result.succeeded} ${result.succeeded === 1 ? 'model' : 'models'} updated.`
      if (result.failed > 0) setError(`${done} ${result.failed} could not be changed and remain selected.`)
      else setNotice(done)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not apply the bulk action.')
    } finally {
      setBusy(false)
    }
  }

  function patchModel(id: string, change: (model: LibraryModel) => LibraryModel) {
    setResults((current) => current && { ...current, items: current.items.map((entry) => entry.id === id ? change(entry) : entry) })
    setLinked((current) => current?.id === id ? change(current) : current)
  }

  async function reloadModel(id: string) {
    const response = await fetch(`${api}/models/${id}`)
    if (response.status === 401) return refreshSession()
    await requireSuccess(response)
    const updated = await response.json() as LibraryModel
    patchModel(id, () => updated)
  }

  const model = editor?.model
  const anyOpen = panel !== null
  const locked = busy || loading || editor !== null || importing || anyOpen
  const listed = results?.items ?? []
  const cards = linked && linked.id === openId && !listed.some((item) => item.id === openId) ? [linked, ...listed] : listed
  return (
    <section aria-labelledby="library-title" aria-busy={loading && !busy} className={loading && !busy ? 'refreshing' : undefined}>
      <div className="library-head">
        <h2 id="library-title">Your library</h2>
        <div className="toolbar">
          {!collectionsSlot && !editor && !importing && <button type="button" className="icon-button" aria-label="Manage collections and tags" title="Manage collections and tags" onClick={() => setManaging(true)}><Settings2 size={16} aria-hidden="true" /></button>}
          {!editor && !importing && <button type="button" disabled={busy || loading || anyOpen} onClick={() => { setError(''); setNotice(''); setImporting(true) }}><Upload size={16} aria-hidden="true" />Import</button>}
          {!editor && !importing && <button type="button" className="primary" disabled={busy || loading || anyOpen} onClick={() => { setError(''); setNotice(''); setEditor({}) }}><Plus size={16} aria-hidden="true" />New model</button>}
        </div>
      </div>
      {dialog}
      {collectionsSlot && createPortal(
        <CollectionNav collections={collectionOptions} selected={filters.collection}
          // The sidebar's collections also bring the library back into view: the app shows it when the address has no view.
          onSelect={(id) => setUrl({ view: null, ...(!editor && !importing ? { ...filterParams({ ...filters, collection: id }), page: null } : {}) })}
          onManage={() => setManaging(true)} />, collectionsSlot)}
      {managing && <Dialog title="Collections and tags" onClose={() => setManaging(false)}>
        <LabelManager refreshSession={refreshSession} changed={() => { setLabelVersion((v) => v + 1); void load(page) }} />
      </Dialog>}
      {importing && <ImportPanel refreshSession={refreshSession} close={(changed) => { setImporting(false); if (changed) void load(0) }} />}
      {editor && <ModelForm model={model} busy={busy} uploads={uploads} onSubmit={save} onCancelUploads={() => uploadAbort.current?.abort()} onCancel={() => { setEditor(null); setError('') }} />}
      <LibraryFilters hidden={editor !== null || importing} filters={filters} active={query !== ''} loading={loading}
        collections={collectionOptions} tags={tagOptions} showCollection={!collectionsSlot} onApply={apply} />
      {!editor && !importing && results !== null && results.items.length > 0 && <BulkBar selected={selected.size} visible={results.items.length}
        busy={busy || loading} collections={collectionOptions} tags={tagOptions}
        onSelectAll={() => setSelected(new Set(results.items.map((item) => item.id)))} onClear={() => setSelected(new Set())} onApply={bulk} />}
      {error && <Toast tone="error" onClose={() => setError('')}>{error}</Toast>}
      {notice && <Toast onClose={() => setNotice('')}>{notice}</Toast>}
      {!editor && !importing && <>
      {loading && results === null && <p role="status">Loading models…</p>}
      {!loading && results === null && <button type="button" onClick={() => load(page)}>Retry library load</button>}
      {!loading && results?.items.length === 0 && (
        <div className="empty-state">
          <Boxes size={32} aria-hidden="true" />
          <p>{query ? 'No models match your search and filters.' : 'Your library is empty.'}</p>
          <p className="muted">{query ? 'Try other words, or clear the filters.' : 'Create a model or import a folder of files to get started.'}</p>
        </div>
      )}
      <div className="model-grid">
      {cards.map((item) => {
        const open = panelFor(item.id)
        const files = item.draftId && (open === 'files' || open === 'preview')
        const thumbnailSaved = (version: number) => patchModel(item.id, (entry) => ({ ...entry, thumbnailUpdatedAt: version }))
        const href = (next: Panel) => hrefWith({ model: item.id, panel: next })
        return (
        <ModelCard key={item.id} item={item} disabled={locked} selected={selected.has(item.id)}
          onSelect={(checked) => setSelected((current) => { const next = new Set(current); if (checked) next.add(item.id); else next.delete(item.id); return next })} filesOpen={!!files}
          hrefs={{ preview: href('preview'), files: href('files'), history: href('history'), organize: href('organize') }}
          onFiles={() => show(item.id, 'files')} onPreview={() => show(item.id, 'preview')} onHistory={() => show(item.id, 'history')} onNewDraft={() => void startDraft(item)} onFavorite={() => void toggleFavorite(item)}
          onOrganize={() => show(item.id, 'organize')} onEdit={() => edit(item.id)} onDelete={() => remove(item)}>
          {open === 'organize' && <ModelLabels modelId={item.id} title={item.title} collections={item.collections}
            tags={item.tags} refreshSession={refreshSession} changed={() => { setLabelVersion((v) => v + 1); return reloadModel(item.id) }} close={() => show(null)} />}
          {open === 'preview' && !item.draftId && <RevisionPreview modelId={item.id} title={item.title} refreshSession={refreshSession}
            startDraft={() => void startDraft(item)} starting={busy}
            close={() => show(null)} thumbnailSaved={thumbnailSaved} />}
          {open === 'history' && <RevisionHistory modelId={item.id} title={item.title} refreshSession={refreshSession}
            starting={busy} startDraft={item.draftId ? undefined : revision => void startDraft(item, revision)}
            resumeDraft={item.draftId ? () => show(item.id, 'files') : undefined}
            close={() => show(null)} changed={() => { void reloadModel(item.id).catch(() => {}) }} />}
          {files && <DraftFiles key={item.draftId} initialUploads={uploads} modelId={item.id} draftId={item.draftId!} title={item.title} revision={item.revision}
            baseId={item.draftBaseId} discarded={() => {
              show(null)
              setLinked(null)
              setNotice(item.revision ? 'Draft discarded. Published revisions are unchanged.' : 'Draft cleared.')
              void load(page)
            }} autoPreview={open === 'preview'}
            refreshSession={refreshSession} close={() => { show(null); void load(page) }}
            published={(sequence) => {
              patchModel(item.id, current => ({ ...current, draftId: null, draftBaseId: null, revision: sequence }))
              show(null)
              setNotice(`Published “${item.title}” as revision ${sequence}.`)
              void load(page)
            }} thumbnailSaved={thumbnailSaved} />}
        </ModelCard>
        )
      })}
      </div>
      </>}
      {!editor && !importing && (page > 0 || results?.hasMore) && (
        <nav className="pager" aria-label="Library pages">
          <button type="button" disabled={locked || page === 0} onClick={() => setUrl({ page: page > 1 ? String(page) : null })}>Previous</button>
          <button type="button" disabled={locked || !results?.hasMore} onClick={() => setUrl({ page: String(page + 2) })}>Next</button>
        </nav>
      )}
    </section>
  )
}
