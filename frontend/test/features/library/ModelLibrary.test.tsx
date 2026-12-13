import { describe, expect, test } from 'bun:test'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { zipSync } from 'three/addons/libs/fflate.module.js'
import { ModelLibrary } from '../../../src/features/library'
import { FakeXhr } from '../../support/fakeXhr'
import { empty, installFetch, json, model, page, problem } from '../../support/fakeApi'

const noRefresh = async () => {}
const labels = [
  ['GET', /\/collections$/, () => [{ id: 'c1', name: 'Shelf', modelCount: 1 }]],
  ['GET', /\/tags$/, () => [{ id: 't1', name: 'printed', modelCount: 1 }]],
] as Parameters<typeof installFetch>

const listed = (calls: ReturnType<typeof installFetch>) =>
  calls.filter((call) => call.method === 'GET' && call.path === '/api/v1/models')

describe('ModelLibrary', () => {
  test('shows an empty library, and models with chips, thumbnails and favorite state', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page([])])
    const { unmount } = render(<ModelLibrary refreshSession={noRefresh} />)
    expect(await screen.findByText('Your library is empty.')).toBeTruthy()
    unmount()

    installFetch(...labels, ['GET', /\/models$/, () => page([
      model({ title: 'Gear', collections: [{ id: 'c1', name: 'Shelf' }], tags: [{ id: 't1', name: 'printed' }], favorite: true, thumbnailUpdatedAt: 5 }),
      model({ id: 'm2', title: 'Hinge', draftId: null }),
    ])])
    render(<ModelLibrary refreshSession={noRefresh} />)
    expect(await screen.findByRole('heading', { name: 'Gear' })).toBeTruthy()
    const gear = screen.getByRole('heading', { name: 'Gear' }).closest('article')!
    expect(within(gear).getByText('Shelf')).toBeTruthy()
    expect(within(gear).getByText('#printed')).toBeTruthy()
    expect(within(gear).getByRole('button', { name: 'Favorite Gear' }).getAttribute('aria-pressed')).toBe('true')
    const hinge = screen.getByRole('heading', { name: 'Hinge' }).closest('article')!
    expect(within(hinge).getByRole('button', { name: 'Favorite Hinge' }).getAttribute('aria-pressed')).toBe('false')
    expect(within(hinge).queryByLabelText('Edit draft files for Hinge')).toBeNull()
  })

  test('creates a model from the form and reloads the first page', async () => {
    let created = false
    const calls = installFetch(...labels,
      ['GET', /\/models$/, () => page(created ? [model({ id: 'm9', title: 'Brand new' })] : [])],
      ['GET', /\/drafts\/d1\/files$/, () => []],
      ['POST', /\/models$/, () => { created = true; return json(model({ id: 'm9', title: 'Brand new' }), 201) }])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByText('Your library is empty.')
    await user.click(screen.getByRole('button', { name: 'New model' }))
    await user.type(screen.getByLabelText('Title'), 'Brand new')
    await user.type(screen.getByLabelText('Author'), 'Me')
    await user.click(screen.getByRole('button', { name: 'Save model' }))
    expect(await screen.findByRole('heading', { name: 'Brand new' })).toBeTruthy()
    expect(await screen.findByText('Add at least one file to publish.')).toBeTruthy()
    expect(screen.getByText('Model created with an initial draft.')).toBeTruthy()
    const post = calls.find((call) => call.method === 'POST')!
    expect(post.body).toContain('title=Brand+new')
    expect(post.body).toContain('author=Me')
  })

  test('edits an existing model with its current values and can cancel', async () => {
    const calls = installFetch(...labels, ['GET', /\/models$/, () => page([model({ description: 'Teeth' })])],
      ['GET', /\/models\/m1$/, () => model({ description: 'Teeth' })],
      ['PUT', /\/models\/m1$/, () => json(model({ title: 'Gear v2' }))])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('button', { name: 'Edit Gear' }))
    expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe('Teeth')
    await user.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.queryByRole('heading', { name: 'Edit model' })).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Edit Gear' }))
    const title = screen.getByLabelText('Title')
    await user.clear(title)
    await user.type(title, 'Gear v2')
    await user.click(screen.getByRole('button', { name: 'Save model' }))
    expect(await screen.findByText('Model updated.')).toBeTruthy()
    expect(calls.find((call) => call.method === 'PUT')!.body).toContain('title=Gear+v2')
  })

  test('shows the server message when saving is refused', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page([])],
      ['POST', /\/models$/, () => problem(400, 'Use an absolute HTTP or HTTPS source URL without credentials.')])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByText('Your library is empty.')
    await user.click(screen.getByRole('button', { name: 'New model' }))
    await user.type(screen.getByLabelText('Title'), 'X')
    await user.click(screen.getByRole('button', { name: 'Save model' }))
    expect((await screen.findByRole('alert')).textContent).toContain('absolute HTTP or HTTPS')
  })

  test('deletes a model only after confirmation', async () => {
    const calls = installFetch(...labels, ['GET', /\/models$/, () => page([model()])], ['DELETE', /\/models\/m1$/, () => empty()])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'Gear' })
    await user.click(screen.getByRole('button', { name: 'Delete Gear' }))
    const dialog = await screen.findByRole('alertdialog')
    expect(within(dialog).getByRole('heading', { name: 'Delete “Gear”?' })).toBeTruthy()
    await user.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
    expect(calls.some((call) => call.method === 'DELETE')).toBe(false)
    await user.click(screen.getByRole('button', { name: 'Delete Gear' }))
    await user.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Delete model' }))
    expect(await screen.findByText('Model deleted.')).toBeTruthy()
  })

  test('keeps unsent search text while editing without fetching another page', async () => {
    const calls = installFetch(...labels, ['GET', /\/models$/, () => page([model()])])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'Gear' })
    await user.type(screen.getByLabelText('Search models'), 'new gear')
    await user.click(screen.getByRole('button', { name: 'New model' }))
    await user.click(screen.getByRole('button', { name: 'Cancel' }))
    expect((screen.getByLabelText('Search models') as HTMLInputElement).value).toBe('new gear')
    expect(listed(calls)).toHaveLength(1)
  })

  test('searches and filters through query parameters and clears them again', async () => {
    const calls = installFetch(...labels, ['GET', /\/models$/, () => page([model()])])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'Gear' })
    await waitFor(() => expect(screen.getByLabelText('Collection').querySelectorAll('option').length).toBe(2))
    expect(listed(calls)[0].query.get('q')).toBeNull()

    await user.type(screen.getByLabelText('Search models'), '  gear box ')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    await waitFor(() => expect(listed(calls).at(-1)!.query.get('q')).toBe('gear box'))
    expect((screen.getByLabelText('Sort by').querySelector('option') as HTMLOptionElement).textContent).toBe('Best match')

    await user.selectOptions(screen.getByLabelText('Collection'), 'c1')
    await user.selectOptions(screen.getByLabelText('Tag'), 't1')
    await user.selectOptions(screen.getByLabelText('Format'), 'step')
    await user.click(screen.getByLabelText('Favorites only'))
    await user.selectOptions(screen.getByLabelText('Sort by'), 'title')
    await waitFor(() => {
      const last = listed(calls).at(-1)!.query
      expect(Object.fromEntries(last)).toEqual({
        page: '0', q: 'gear box', collection: 'c1', tag: 't1', format: 'step', favorite: 'true', sort: 'title' })
    })

    await user.click(screen.getByRole('button', { name: 'Clear search and filters' }))
    await waitFor(() => expect(Object.fromEntries(listed(calls).at(-1)!.query)).toEqual({ page: '0' }))
    expect((screen.getByLabelText('Search models') as HTMLInputElement).value).toBe('')
    expect(screen.queryByRole('button', { name: 'Clear search and filters' })).toBeNull()
  })

  test('explains when nothing matches the search', async () => {
    installFetch(...labels, ['GET', /\/models$/, (call) => page(call.query.get('q') ? [] : [model()])])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'Gear' })
    await user.type(screen.getByLabelText('Search models'), 'zzz')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    expect(await screen.findByText('No models match your search and filters.')).toBeTruthy()
  })

  test('toggles a favorite and keeps the current page', async () => {
    let favorite = false
    const calls = installFetch(...labels, ['GET', /\/models$/, () => page([model({ favorite })], true)],
      ['PUT', /\/models\/m1\/favorite$/, () => { favorite = true; return empty() }],
      ['DELETE', /\/models\/m1\/favorite$/, () => { favorite = false; return empty() }])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    const button = await screen.findByRole('button', { name: 'Favorite Gear' })
    await user.click(button)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Favorite Gear' }).getAttribute('aria-pressed')).toBe('true'))
    await user.click(screen.getByRole('button', { name: 'Favorite Gear' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Favorite Gear' }).getAttribute('aria-pressed')).toBe('false'))
    expect(calls.filter((call) => call.path.endsWith('/favorite')).map((call) => call.method)).toEqual(['PUT', 'DELETE'])
  })

  test('pages forwards and backwards', async () => {
    const calls = installFetch(...labels, ['GET', /\/models$/, (call) =>
      call.query.get('page') === '1' ? page([model({ id: 'm2', title: 'Second' })]) : page([model()], true)])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'Gear' })
    expect((screen.getByRole('button', { name: 'Previous' }) as HTMLButtonElement).disabled).toBe(true)
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('heading', { name: 'Second' })).toBeTruthy()
    expect((screen.getByRole('button', { name: 'Next' }) as HTMLButtonElement).disabled).toBe(true)
    await user.click(screen.getByRole('button', { name: 'Previous' }))
    expect(await screen.findByRole('heading', { name: 'Gear' })).toBeTruthy()
    expect(listed(calls).map((call) => call.query.get('page'))).toEqual(['0', '1', '0'])
  })

  test('falls back to the first page when the current page becomes empty', async () => {
    installFetch(...labels, ['GET', /\/models$/, (call) =>
      call.query.get('page') === '1' ? page([]) : page([model()], true)])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'Gear' })
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('heading', { name: 'Gear' })).toBeTruthy()
    expect((screen.getByRole('button', { name: 'Previous' }) as HTMLButtonElement).disabled).toBe(true)
  })

  test('shows a load error with a retry that recovers', async () => {
    let failing = true
    installFetch(...labels, ['GET', /\/models$/, () => failing ? problem(500, 'Storage is unavailable.') : page([model()])])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    expect((await screen.findByRole('alert')).textContent).toBe('Storage is unavailable.')
    failing = false
    await user.click(screen.getByRole('button', { name: 'Retry library load' }))
    expect(await screen.findByRole('heading', { name: 'Gear' })).toBeTruthy()
  })

  test('hands an expired session back to the app', async () => {
    let refreshed = 0
    installFetch(...labels, ['GET', /\/models$/, () => problem(401, 'Sign in')])
    render(<ModelLibrary refreshSession={async () => { refreshed++ }} />)
    await waitFor(() => expect(refreshed).toBe(1))
  })

  test('organizes a model: labels refresh on the card and in the filter options', async () => {
    let assigned = false
    installFetch(...labels,
      ['GET', /\/models$/, () => page([model()])],
      ['GET', /\/models\/m1$/, () => model({ collections: assigned ? [{ id: 'c1', name: 'Shelf' }] : [] })],
      ['PUT', /\/models\/m1\/collections\/c1$/, () => { assigned = true; return empty() }])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('link', { name: 'Organize Gear' }))
    const panel = await screen.findByRole('region', { name: 'Organize Gear' })
    await user.click(await within(panel).findByRole('checkbox', { name: 'Shelf' }))
    await waitFor(() => expect(within(screen.getByRole('heading', { name: 'Gear' }).closest('article')!).getAllByText('Shelf').length).toBeGreaterThan(0))
    await user.click(within(panel).getByRole('button', { name: 'Done' }))
    expect(screen.queryByRole('region', { name: 'Organize Gear' })).toBeNull()
  })

  test('opens the import panel in place of the other controls and refreshes the list after an import', async () => {
    let imported = false
    const calls = installFetch(...labels,
      ['GET', /\/models$/, () => page(imported ? [model({ id: 'm7', title: 'Imported one' })] : [])],
      ['POST', /\/models$/, () => { imported = true; return json({ id: 'm7', draftId: 'd7' }, 201) }])
    const realXhr = globalThis.XMLHttpRequest
    FakeXhr.instances = []
    FakeXhr.outcome = (xhr) => xhr.finish(201)
    globalThis.XMLHttpRequest = FakeXhr as unknown as typeof XMLHttpRequest
    try {
      const user = userEvent.setup()
      render(<ModelLibrary refreshSession={noRefresh} />)
      await screen.findByText('Your library is empty.')
      await user.click(screen.getByRole('button', { name: 'Import' }))
      expect(screen.getByRole('region', { name: 'Import models' })).toBeTruthy()
      expect(screen.queryByRole('button', { name: 'New model' })).toBeNull()
      expect(screen.queryByRole('search')).toBeNull()

      await user.click(screen.getByRole('button', { name: 'Cancel' }))
      expect(screen.queryByRole('region', { name: 'Import models' })).toBeNull()
      expect(calls.filter((call) => call.method === 'GET' && call.path === '/api/v1/models')).toHaveLength(1)

      await user.click(screen.getByRole('button', { name: 'Import' }))
      const file = new File(['x'], 'part.stl')
      const { fireEvent } = await import('@testing-library/react')
      fireEvent.change(screen.getByLabelText('Choose files'), { target: { files: [file] } })
      await user.click(await screen.findByRole('button', { name: 'Import 1 model (1 file)' }))
      await user.click(await screen.findByRole('button', { name: 'Done' }))
      expect(await screen.findByRole('heading', { name: 'Imported one' })).toBeTruthy()
    } finally {
      globalThis.XMLHttpRequest = realXhr
    }
  })

  test('shows the published revision, and no Files button once a model has no draft', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page([
      model({ id: 'a', title: 'Fresh', revision: null }),
      model({ id: 'b', title: 'Released', revision: 3, draftId: null }),
    ])])
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'Released' })
    expect(screen.getByText('Published r3')).toBeTruthy()
    expect(screen.getByText('Draft')).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Edit draft files for Fresh' })).toBeTruthy()
    expect(screen.queryByLabelText('Edit draft files for Released')).toBeNull()
  })

  test('starts a new draft from a published model and opens its files', async () => {
    let drafted = false
    const calls = installFetch(...labels,
      ['GET', /\/models$/, () => page([model({ id: 'b', title: 'Released', revision: 1, draftId: drafted ? 'd9' : null })])],
      ['POST', /\/models\/b\/drafts$/, () => { drafted = true; return json({ id: 'd9', baseRevisionId: 'r1', fileCount: 2 }, 201) }],
      ['GET', /\/drafts\/d9\/files$/, () => []])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('button', { name: 'New draft for Released' }))
    expect(await screen.findByRole('region', { name: 'Draft files' })).toBeTruthy()
    expect(calls.some((call) => call.method === 'POST' && call.path.endsWith('/models/b/drafts'))).toBe(true)
    expect(screen.queryByRole('button', { name: 'New draft for Released' })).toBeNull()
    expect(screen.getByText('Draft open')).toBeTruthy()
  })

  test('shows why a new draft could not be started', async () => {
    installFetch(...labels,
      ['GET', /\/models$/, () => page([model({ id: 'b', title: 'Released', revision: 1, draftId: null })])],
      ['POST', /\/models\/b\/drafts$/, () => problem(409, 'This model already has a draft.')])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('button', { name: 'New draft for Released' }))
    expect((await screen.findByRole('alert')).textContent).toContain('already has a draft')
  })

  test('drafts from an older revision without changing the current one and confirms the published number', async () => {
    let published = false
    const calls = installFetch(...labels,
      ['GET', /\/models$/, () => page([model({ id: 'm1', revision: published ? 3 : 2, draftId: null })])],
      ['GET', /\/revisions$/, () => [{ id: 'old', sequence: 1, publishedAt: 1, fileCount: 1, current: false }]],
      ['POST', /\/drafts$/, () => json({ id: 'copy' }, 201)],
      ['GET', /\/drafts\/copy\/files$/, () => [{ id: 'f', path: 'gear.obj', sizeBytes: 32, format: 'obj', createdAt: 1, kind: 'MESH', metadata: null, sha256: 'abc' }]],
      ['POST', /\/drafts\/copy\/publish$/, () => { published = true; return json({ sequence: 3 }, 201) }])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('link', { name: 'History of Gear' }))
    await user.click(await screen.findByRole('button', { name: 'Draft from r1' }))
    await screen.findByText('gear.obj')
    expect(calls.find(c => c.method === 'POST')?.body).toBe('revision=old')
    expect(calls.some(c => c.method === 'PUT')).toBe(false)
    expect(screen.getByText('Published r2')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Review & publish' }))
    await user.click(await screen.findByRole('button', { name: 'Publish' }))
    expect(await screen.findByText('Published “Gear” as revision 3.')).toBeTruthy()
    expect(await screen.findByText('Published r3')).toBeTruthy()
  })

  test('opens the revision history of a published model and refreshes the card after a change', async () => {
    let revision = 2
    installFetch(...labels,
      ['GET', /\/models$/, () => page([model({ id: 'b', title: 'Released', revision, draftId: null })])],
      ['GET', /\/models\/b$/, () => model({ id: 'b', title: 'Released', revision, draftId: null })],
      ['GET', /\/models\/b\/revisions$/, () => [
        { id: 'r2', sequence: 2, changelog: null, publishedAt: 2, fileCount: 1, current: revision === 2 },
        { id: 'r1', sequence: 1, changelog: null, publishedAt: 1, fileCount: 1, current: revision === 1 },
      ]],
      ['PUT', /\/revisions\/r1\/current$/, () => { revision = 1; return empty() }])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    expect(await screen.findByText('Published r2')).toBeTruthy()
    await user.click(screen.getByRole('link', { name: 'History of Released' }))
    await user.click(await screen.findByRole('button', { name: 'Make r1 current' }))
    expect(await screen.findByText('Published r1')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Close history' }))
    expect(screen.queryByRole('region', { name: 'Revision history of Released' })).toBeNull()
  })

  test('restores the filters, page and open panel from the address, and keeps them in it', async () => {
    window.history.replaceState(null, '', '/?q=gear&collection=c1&favorite=true&sort=title&page=2&model=b&panel=history')
    const calls = installFetch(...labels,
      ['GET', /\/models$/, () => page([model({ id: 'b', title: 'Released', revision: 2, draftId: null })], true)],
      ['GET', /\/models\/b\/revisions$/, () => [{ id: 'r2', sequence: 2, changelog: null, publishedAt: 2, fileCount: 1, current: true }]])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    expect(await screen.findByRole('region', { name: 'Revision history of Released' })).toBeTruthy()
    const query = listed(calls)[0]!.query
    expect(Object.fromEntries(query)).toEqual({ page: '1', q: 'gear', collection: 'c1', favorite: 'true', sort: 'title' })
    expect((screen.getByLabelText('Search models') as HTMLInputElement).value).toBe('gear')
    expect(listed(calls)).toHaveLength(1)

    await user.click(screen.getByRole('button', { name: 'Close history' }))
    expect(new URLSearchParams(window.location.search).get('model')).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Next' }))
    await waitFor(() => expect(listed(calls).at(-1)!.query.get('page')).toBe('2'))
    expect(new URLSearchParams(window.location.search).get('page')).toBe('3')
  })

  test('goes back and forward through pages and panels', async () => {
    const calls = installFetch(...labels,
      ['GET', /\/models$/, () => page([model({ id: 'b', title: 'Released', revision: 2, draftId: null })], true)],
      ['GET', /\/models\/b\/revisions$/, () => []])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'Released' })
    await user.click(screen.getByRole('button', { name: 'Next' }))
    await waitFor(() => expect(listed(calls).at(-1)!.query.get('page')).toBe('1'))
    await user.click(screen.getByRole('link', { name: 'History of Released' }))
    expect(await screen.findByRole('region', { name: 'Revision history of Released' })).toBeTruthy()

    act(() => window.history.back())
    await waitFor(() => expect(screen.queryByRole('region', { name: 'Revision history of Released' })).toBeNull())
    act(() => window.history.back())
    await waitFor(() => expect(listed(calls).at(-1)!.query.get('page')).toBe('0'))
    expect(window.location.search).toBe('')
    act(() => window.history.forward())
    await waitFor(() => expect(listed(calls).at(-1)!.query.get('page')).toBe('1'))
  })

  test('links each panel so a middle click or Ctrl-click opens it in a new tab, and a plain click opens it here', async () => {
    window.history.replaceState(null, '', '/?collection=c1')
    installFetch(...labels,
      ['GET', /\/models$/, () => page([model({ id: 'b', title: 'Released', revision: 2, draftId: null })])],
      ['GET', /\/models\/b\/revisions$/, () => []])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    const title = within(await screen.findByRole('heading', { name: 'Released' })).getByRole('link')
    expect(title.getAttribute('href')).toBe('/?collection=c1&model=b&panel=preview')
    expect(screen.getByRole('link', { name: 'History of Released' }).getAttribute('href')).toBe('/?collection=c1&model=b&panel=history')

    // A modified click is left to the browser (fireEvent answers true when not prevented), which opens a new tab.
    const history = screen.getByRole('link', { name: 'History of Released' })
    for (const modifier of ['ctrlKey', 'metaKey', 'shiftKey']) {
      const event = new MouseEvent('click', { bubbles: true, cancelable: true, [modifier]: true })
      // Checked on window, after React's handler has run; happy-dom would then follow the link in this page, a real browser opens a new tab.
      window.addEventListener('click', (seen) => { expect(seen.defaultPrevented).toBe(false); seen.preventDefault() }, { once: true })
      history.dispatchEvent(event)
    }
    expect(window.location.search).toBe('?collection=c1')
    expect(screen.queryByRole('region', { name: 'Revision history of Released' })).toBeNull()

    await user.click(screen.getByRole('link', { name: 'History of Released' }))
    expect(await screen.findByRole('region', { name: 'Revision history of Released' })).toBeTruthy()
    // While a panel is open the other actions are locked in the page, and not offered as links.
    expect(screen.queryByRole('link', { name: 'Organize Released' })).toBeNull()
  })

  test('opens a linked model that is not on the listed page, and says when it is gone', async () => {
    window.history.replaceState(null, '', '/?model=b&panel=history')
    installFetch(...labels,
      ['GET', /\/models$/, () => page([model()])],
      ['GET', /\/models\/b$/, () => model({ id: 'b', title: 'Elsewhere', revision: 1, draftId: null })],
      ['GET', /\/models\/b\/revisions$/, () => []],
      ['GET', /\/models\/gone$/, () => problem(404, 'Not found')])
    const { unmount } = render(<ModelLibrary refreshSession={noRefresh} />)
    expect(await screen.findByRole('region', { name: 'Revision history of Elsewhere' })).toBeTruthy()
    expect(screen.getByRole('heading', { name: 'Gear' })).toBeTruthy()
    unmount()

    window.history.replaceState(null, '', '/?model=gone&panel=files')
    render(<ModelLibrary refreshSession={noRefresh} />)
    expect((await screen.findByRole('alert')).textContent).toContain('could not be found')
    expect(window.location.search).toBe('')
  })

  test('creates a model with files in one step and uploads them into its draft', async () => {
    const calls = installFetch(...labels,
      ['GET', /\/models$/, () => page([])],
      ['GET', /\/models\/m9$/, () => model({ id: 'm9', thumbnailUpdatedAt: 1 })],
      ['GET', /\/drafts\/d9\/files$/, () => []],
      ['POST', /\/models$/, () => json(model({ id: 'm9', draftId: 'd9', title: 'With files' }), 201)])
    const realXhr = globalThis.XMLHttpRequest
    FakeXhr.instances = []
    FakeXhr.outcome = (xhr) => xhr.finish(201)
    globalThis.XMLHttpRequest = FakeXhr as unknown as typeof XMLHttpRequest
    try {
      const user = userEvent.setup()
      render(<ModelLibrary refreshSession={noRefresh} />)
      await screen.findByText('Your library is empty.')
      await user.click(screen.getByRole('button', { name: 'New model' }))
      await user.type(screen.getByLabelText('Title'), 'With files')
      await user.upload(screen.getByLabelText('Choose files'), new File(['solid'], 'gear.stl'))
      expect(screen.getByRole('list', { name: 'Files to upload' }).textContent).toContain('gear.stl')
      await user.click(screen.getByRole('button', { name: 'Save model and upload 1 file' }))
      expect(await screen.findByText('Model created with 1 file.')).toBeTruthy()
      expect(FakeXhr.instances).toHaveLength(1)
      expect(FakeXhr.instances[0].url).toContain('/models/m9/drafts/d9/files/')
      expect(FakeXhr.instances[0].headers['x-meshary-path']).toBe('gear.stl')
      expect(calls.find((call) => call.method === 'POST')!.body).toContain('importKey=')
    } finally {
      globalThis.XMLHttpRequest = realXhr
    }
  })

  test('reports files that fail to upload but keeps the created model', async () => {
    installFetch(...labels,
      ['GET', /\/models$/, () => page([])],
      ['GET', /\/drafts\/d9\/files$/, () => []],
      ['POST', /\/models$/, () => json(model({ id: 'm9', draftId: 'd9' }), 201)])
    const realXhr = globalThis.XMLHttpRequest
    FakeXhr.instances = []
    FakeXhr.outcome = (xhr) => xhr.finish(415, { detail: 'Unsupported file type.' })
    globalThis.XMLHttpRequest = FakeXhr as unknown as typeof XMLHttpRequest
    try {
      const user = userEvent.setup()
      render(<ModelLibrary refreshSession={noRefresh} />)
      await screen.findByText('Your library is empty.')
      await user.click(screen.getByRole('button', { name: 'New model' }))
      await user.type(screen.getByLabelText('Title'), 'Odd')
      await user.upload(screen.getByLabelText('Choose files'), new File(['x'], 'a.svg'))
      await user.click(screen.getByRole('button', { name: /Save model and upload/ }))
      expect(await screen.findByText(/1 of 1 files did not upload/)).toBeTruthy()
      expect(screen.getByText('Unsupported file type.')).toBeTruthy()
      await user.click(await screen.findByRole('button', { name: 'Retry upload of a.svg' }))
      expect(FakeXhr.instances).toHaveLength(2)
      expect(FakeXhr.instances[1].url).toBe(FakeXhr.instances[0].url)
    } finally {
      globalThis.XMLHttpRequest = realXhr
    }
  })

  test('shows only the form while editing, without the list or its controls', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page([model()])], ['GET', /\/models\/m1$/, () => model()])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('button', { name: 'Edit Gear' }))
    expect(await screen.findByRole('heading', { name: 'Edit model' })).toBeTruthy()
    expect(screen.queryByRole('checkbox', { name: 'Select Gear' })).toBeNull()
    expect(screen.queryByLabelText('History of Gear')).toBeNull()
    expect(screen.queryByRole('search')).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Back to library' }))
    expect(screen.getByRole('checkbox', { name: 'Select Gear' })).toBeTruthy()
  })

  test('lists collections in the sidebar slot, filters by one, and drops the collection select from the filters', async () => {
    const calls = installFetch(
      ['GET', /\/collections$/, () => [{ id: 'c1', name: 'Shelf', modelCount: 3 }, { id: 'c2', name: 'Robots', modelCount: 0 }]],
      ['GET', /\/tags$/, () => []],
      ['GET', /\/models$/, () => page([model()])])
    const slot = document.createElement('div')
    document.body.append(slot)
    window.history.replaceState(null, '', '/?view=settings')
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} collectionsSlot={slot} />)
    const nav = await within(slot).findByRole('navigation', { name: 'Collections' })
    expect(within(nav).getByRole('button', { name: /All models/ }).getAttribute('aria-current')).toBe('true')
    expect(screen.queryByLabelText('Collection')).toBeNull()
    await user.click(await within(nav).findByRole('button', { name: /Shelf/ }))
    await waitFor(() => expect(calls.filter((call) => call.path === '/api/v1/models').at(-1)!.query.get('collection')).toBe('c1'))
    expect(within(nav).getByRole('button', { name: /Shelf/ }).getAttribute('aria-current')).toBe('true')
    // Choosing a collection from the settings screen brings the library back.
    expect(window.location.search).toBe('?collection=c1')
    await user.click(within(nav).getByRole('button', { name: /All models/ }))
    await waitFor(() => expect(calls.filter((call) => call.path === '/api/v1/models').at(-1)!.query.get('collection')).toBeNull())
    slot.remove()
  })

  test('fills the title from the first chosen file unless a title was typed', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page([])])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByText('Your library is empty.')
    await user.click(screen.getByRole('button', { name: 'New model' }))
    await user.upload(screen.getByLabelText('Choose files'), new File(['x'], 'planetary_gearbox-v2.stl'))
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('Planetary gearbox v2')
    await user.upload(screen.getByLabelText('Choose files'), new File(['x'], 'other.stl'))
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('Planetary gearbox v2')

    await user.click(screen.getByRole('button', { name: 'Back to library' }))
    await user.click(screen.getByRole('button', { name: 'New model' }))
    await user.type(screen.getByLabelText('Title'), 'Mine')
    await user.upload(screen.getByLabelText('Choose files'), new File(['x'], 'ignored_name.stl'))
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('Mine')
  })

  test('fills Author and License from a 3MF, without overwriting what was typed', async () => {
    const zipped = zipSync({
      '3D/3dmodel.model': new TextEncoder().encode('<model><metadata name="Designer">SD-3D</metadata><metadata name="License">BY-NC-SA</metadata></model>'),
    })
    const threeMf = () => new File([zipped], 'clip.3mf')
    installFetch(...labels, ['GET', /\/models$/, () => page([])])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByText('Your library is empty.')
    await user.click(screen.getByRole('button', { name: 'New model' }))
    await user.upload(screen.getByLabelText('Choose files'), threeMf())
    await waitFor(() => expect((screen.getByLabelText('Author') as HTMLInputElement).value).toBe('SD-3D'))
    expect((screen.getByLabelText('License') as HTMLInputElement).value).toBe('BY-NC-SA')

    await user.click(screen.getByRole('button', { name: 'Back to library' }))
    await user.click(screen.getByRole('button', { name: 'New model' }))
    await user.type(screen.getByLabelText('Author'), 'Me')
    await user.upload(screen.getByLabelText('Choose files'), threeMf())
    await waitFor(() => expect((screen.getByLabelText('License') as HTMLInputElement).value).toBe('BY-NC-SA'))
    expect((screen.getByLabelText('Author') as HTMLInputElement).value).toBe('Me')
  })

  test('keeps chosen files even though the browser empties the file input right after the change', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page([])])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByText('Your library is empty.')
    await user.click(screen.getByRole('button', { name: 'New model' }))
    const input = screen.getByLabelText('Choose files') as HTMLInputElement
    const live = [new File(['x'], 'bracket.stl')] as unknown as FileList
    Object.defineProperty(input, 'files', { value: live, configurable: true })
    Object.defineProperty(input, 'value', { get: () => '', set: () => { (live as unknown as File[]).length = 0 }, configurable: true })
    fireEvent.change(input)
    expect(screen.getByRole('list', { name: 'Files to upload' }).textContent).toContain('bracket.stl')
    expect(screen.getByRole('button', { name: 'Save model and upload 1 file' })).toBeTruthy()
  })
})
