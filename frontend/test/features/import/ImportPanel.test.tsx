import { afterEach, beforeEach, describe, expect, test } from 'bun:test'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ImportPanel } from '../../../src/features/import'
import { FakeXhr } from '../../support/fakeXhr'
import { installFetch, json, problem, type Call } from '../../support/fakeApi'

const realXhr = globalThis.XMLHttpRequest
beforeEach(() => {
  FakeXhr.instances = []
  FakeXhr.outcome = (xhr) => xhr.finish(201)
  globalThis.XMLHttpRequest = FakeXhr as unknown as typeof XMLHttpRequest
})
afterEach(() => { globalThis.XMLHttpRequest = realXhr })

const picked = (path: string) => {
  const file = new File([`data of ${path}`], path.slice(path.lastIndexOf('/') + 1))
  Object.defineProperty(file, 'webkitRelativePath', { value: path.includes('/') ? path : '' })
  return file
}
const choose = (...paths: string[]) => fireEvent.change(screen.getByLabelText('Choose a folder'), { target: { files: paths.map(picked) } })

const library = ['Lib/Arm/arm.stl', 'Lib/Arm/docs/notes.txt', 'Lib/Gear/gear.step', 'Lib/Gear/tool.exe']

/** Answers model creation by title (idempotent by import key) like the real server. */
function server(options: { failTitle?: string; unauthorized?: boolean } = {}) {
  const byKey = new Map<string, { id: string; draftId: string }>()
  const calls = installFetch(['POST', /\/models$/, (call: Call) => {
    const body = new URLSearchParams(call.body!)
    if (options.unauthorized) return problem(401, 'Sign in')
    if (body.get('title') === options.failTitle) return problem(400, 'The model could not be created.')
    const key = body.get('importKey')!
    const existing = byKey.get(key)
    if (existing) return json({ id: existing.id, draftId: existing.draftId, title: body.get('title') }, 200)
    const created = { id: `model-${byKey.size + 1}`, draftId: `draft-${byKey.size + 1}` }
    byKey.set(key, created)
    return json({ ...created, title: body.get('title') }, 201)
  }])
  return calls
}

const uploads = () => FakeXhr.instances.map((xhr) => ({ url: xhr.url, path: decodeURIComponent(xhr.headers['x-printory-path']) }))
const modelPosts = (calls: Call[]) => calls.filter((call) => call.method === 'POST' && call.path === '/api/v1/models')

describe('ImportPanel', () => {
  test('previews the grouping, then creates one model per folder and uploads its files', async () => {
    const calls = server()
    const closed: boolean[] = []
    const user = userEvent.setup()
    render(<ImportPanel refreshSession={async () => {}} close={(changed) => closed.push(changed)} />)
    choose(...library)

    const list = await screen.findByRole('list', { name: 'Models to import' })
    expect(within(list).getAllByRole('textbox').map((input) => (input as HTMLInputElement).value)).toEqual(['Arm', 'Gear'])
    expect(screen.getByText('1 file is not a supported type and will be skipped.')).toBeTruthy()
    expect(modelPosts(calls)).toHaveLength(0)

    await user.click(screen.getByRole('button', { name: 'Import 2 models (3 files)' }))
    expect(await screen.findByText('Imported 2 models.')).toBeTruthy()
    expect(modelPosts(calls).map((call) => new URLSearchParams(call.body!).get('title'))).toEqual(['Arm', 'Gear'])
    expect(modelPosts(calls).every((call) => /^[0-9a-f-]{36}$/.test(new URLSearchParams(call.body!).get('importKey')!))).toBe(true)
    expect(uploads()).toEqual([
      { url: expect.stringMatching(/\/models\/model-1\/drafts\/draft-1\/files\//), path: 'arm.stl' },
      { url: expect.stringMatching(/\/models\/model-1\/drafts\/draft-1\/files\//), path: 'docs/notes.txt' },
      { url: expect.stringMatching(/\/models\/model-2\/drafts\/draft-2\/files\//), path: 'gear.step' },
    ])
    await user.click(screen.getByRole('button', { name: 'Done' }))
    expect(closed).toEqual([true])
  })

  test('switches to one model per file, and respects renamed and unticked models', async () => {
    const calls = server()
    const user = userEvent.setup()
    render(<ImportPanel refreshSession={async () => {}} close={() => {}} />)
    choose(...library)
    await screen.findByRole('list', { name: 'Models to import' })
    await user.click(screen.getByLabelText('One model per file'))
    const titles = () => within(screen.getByRole('list', { name: 'Models to import' })).getAllByRole('textbox').map((input) => (input as HTMLInputElement).value)
    expect(titles()).toEqual(['arm', 'notes', 'gear'])

    await user.click(screen.getByLabelText('Import notes'))
    const first = within(screen.getByRole('list', { name: 'Models to import' })).getAllByRole('textbox')[0]
    await user.clear(first)
    await user.type(first, 'Robot arm')
    await user.click(screen.getByRole('button', { name: 'Import 2 models (2 files)' }))
    expect(await screen.findByText('Imported 2 models.')).toBeTruthy()
    expect(modelPosts(calls).map((call) => new URLSearchParams(call.body!).get('title'))).toEqual(['Robot arm', 'gear'])
  })

  test('says so when nothing in the selection can be imported', async () => {
    const user = userEvent.setup()
    server()
    const closed: boolean[] = []
    render(<ImportPanel refreshSession={async () => {}} close={(changed) => closed.push(changed)} />)
    choose('Lib/a.exe', 'Lib/b.gcode')
    expect(await screen.findByText('No supported files were found in your selection.')).toBeTruthy()
    expect((screen.getByRole('button', { name: /Import 0 models/ }) as HTMLButtonElement).disabled).toBe(true)
    await user.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(closed).toEqual([false])
  })

  test('refuses an oversized selection before showing a preview', async () => {
    server()
    render(<ImportPanel refreshSession={async () => {}} close={() => {}} />)
    const many = Array.from({ length: 2001 }, (_, index) => picked(`Lib/M${index}/f.stl`))
    fireEvent.change(screen.getByLabelText('Choose a folder'), { target: { files: many } })
    expect((await screen.findByRole('alert')).textContent).toContain('at most 2000 files')
    expect(screen.queryByRole('list', { name: 'Models to import' })).toBeNull()
  })

  test('reports failed files, keeps successful ones, and retries only what failed with the same keys and file ids', async () => {
    const calls = server()
    let attempt = 0
    FakeXhr.outcome = (xhr) => {
      attempt++
      // The second upload of the first run is rejected; every later request succeeds.
      if (attempt === 2) xhr.finish(415, { detail: 'That file type is not supported.' })
      else xhr.finish(201)
    }
    const user = userEvent.setup()
    render(<ImportPanel refreshSession={async () => {}} close={() => {}} />)
    choose(...library)
    await user.click(await screen.findByRole('button', { name: 'Import 2 models (3 files)' }))

    expect(await screen.findByText('1 of 2 models imported; 1 need attention.')).toBeTruthy()
    const results = screen.getByRole('list', { name: 'Import results' })
    expect(within(results).getByText('Some files failed')).toBeTruthy()
    expect(within(results).getByText('docs/notes.txt: That file type is not supported.')).toBeTruthy()
    const firstKeys = modelPosts(calls).map((call) => new URLSearchParams(call.body!).get('importKey'))
    const firstIds = FakeXhr.instances.map((xhr) => xhr.url.split('/').pop())

    await user.click(screen.getByRole('button', { name: 'Retry failed items' }))
    expect(await screen.findByText('Imported 2 models.')).toBeTruthy()
    expect(FakeXhr.instances).toHaveLength(4)
    expect(uploads()[3].path).toBe('docs/notes.txt')
    expect(FakeXhr.instances[3].url.split('/').pop()).toBe(firstIds[1])
    expect(FakeXhr.instances[3].url).toContain('/models/model-1/drafts/draft-1/')
    // Both models already exist, so the retry reuses them instead of asking the server again.
    expect(modelPosts(calls).map((call) => new URLSearchParams(call.body!).get('importKey'))).toEqual(firstKeys)
  })

  test('shows a model that could not be created and imports it on retry', async () => {
    let failing = true
    const byTitle = new Map<string, string>()
    const calls = installFetch(['POST', /\/models$/, (call: Call) => {
      const title = new URLSearchParams(call.body!).get('title')!
      if (title === 'Gear' && failing) return problem(500, 'Storage is unavailable.')
      const id = byTitle.get(title) ?? `m-${byTitle.size + 1}`
      byTitle.set(title, id)
      return json({ id, draftId: `d-${id}` }, 201)
    }])
    const user = userEvent.setup()
    render(<ImportPanel refreshSession={async () => {}} close={() => {}} />)
    choose(...library)
    await user.click(await screen.findByRole('button', { name: 'Import 2 models (3 files)' }))
    const results = await screen.findByRole('list', { name: 'Import results' })
    await waitFor(() => expect(within(results).getByText('Failed')).toBeTruthy())
    expect(within(results).getByRole('alert').textContent).toContain('Storage is unavailable.')
    expect(uploads().map((item) => item.path)).toEqual(['arm.stl', 'docs/notes.txt'])

    failing = false
    await user.click(screen.getByRole('button', { name: 'Retry failed items' }))
    expect(await screen.findByText('Imported 2 models.')).toBeTruthy()
    expect(uploads().map((item) => item.path)).toEqual(['arm.stl', 'docs/notes.txt', 'gear.step'])
    expect(modelPosts(calls).map((call) => new URLSearchParams(call.body!).get('title'))).toEqual(['Arm', 'Gear', 'Gear'])
  })

  test('can be cancelled, leaving finished models and offering a retry for the rest', async () => {
    server()
    FakeXhr.outcome = () => {}
    const user = userEvent.setup()
    render(<ImportPanel refreshSession={async () => {}} close={() => {}} />)
    choose(...library)
    await user.click(await screen.findByRole('button', { name: 'Import 2 models (3 files)' }))
    await user.click(await screen.findByRole('button', { name: 'Cancel import' }))
    expect(await screen.findByRole('button', { name: 'Retry failed items' })).toBeTruthy()
    expect(screen.getAllByText(/not uploaded \(cancelled\)/).length).toBeGreaterThan(0)
    expect(screen.queryByRole('button', { name: 'Cancel import' })).toBeNull()
  })

  test('hands an expired session back to the app', async () => {
    let refreshed = 0
    server({ unauthorized: true })
    const user = userEvent.setup()
    render(<ImportPanel refreshSession={async () => { refreshed++ }} close={() => {}} />)
    choose(...library)
    await user.click(await screen.findByRole('button', { name: 'Import 2 models (3 files)' }))
    await waitFor(() => expect(refreshed).toBe(1))
  })
})
