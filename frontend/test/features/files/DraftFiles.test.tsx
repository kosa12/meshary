import { afterEach, beforeEach, describe, expect, test } from 'bun:test'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { DraftFiles } from '../../../src/features/files'
import { FakeXhr } from '../../support/fakeXhr'
import { empty, installFetch, json, problem } from '../../support/fakeApi'

const noRefresh = async () => {}
const props = { discarded: () => {}, title: 'Gear', revision: null, modelId: 'm1', draftId: 'd1', close: () => {}, refreshSession: noRefresh, thumbnailSaved: () => {}, published: () => {} }

const stored = (overrides: Record<string, unknown> = {}) => ({
  id: 'f1', path: 'parts/gear.stl', sizeBytes: 2048, kind: 'MESH', createdAt: 1_700_000_000_000, format: 'stl',
  sha256: 'ab'.repeat(32), metadata: null, ...overrides,
})
const list = (files: unknown[]) => ['GET', /\/drafts\/d1\/files$/, () => files] as Parameters<typeof installFetch>[0]

const realXhr = globalThis.XMLHttpRequest
beforeEach(() => {
  FakeXhr.instances = []
  FakeXhr.outcome = (xhr) => xhr.finish(201)
  globalThis.XMLHttpRequest = FakeXhr as unknown as typeof XMLHttpRequest
})
afterEach(() => { globalThis.XMLHttpRequest = realXhr })

const pick = (label: string, ...files: File[]) => {
  const input = screen.getByLabelText(label) as HTMLInputElement
  fireEvent.change(input, { target: { files } })
}

describe('DraftFiles', () => {
  test('shows an empty draft and closes', async () => {
    installFetch(list([]))
    let closed = 0
    const user = userEvent.setup()
    render(<DraftFiles {...props} close={() => { closed++ }} />)
    expect(await screen.findByText('Add at least one file to publish.')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Close files' }))
    expect(closed).toBe(1)
  })

  test('lists stored files with kind, size, download link, details and preview only for meshes', async () => {
    installFetch(list([
      stored(),
      stored({ id: 'f2', path: 'notes.pdf', kind: 'DOCUMENT', format: 'pdf', sizeBytes: 10 }),
      stored({ id: 'f3', path: 'cube.step', kind: 'CAD', format: 'step', metadata: {
        status: 'SUCCEEDED', dimensions: [10, 20, 30.5], unit: 'mm', triangles: 1200, objects: 2, error: null, updatedAt: 1 } }),
      stored({ id: 'f4', path: 'bad.obj', format: 'obj', metadata: { status: 'FAILED', dimensions: null, unit: null, triangles: null, objects: null, error: 'Not a mesh', updatedAt: 1 } }),
    ]))
    render(<DraftFiles {...props} />)
    const link = await screen.findByRole('link', { name: 'parts/gear.stl' })
    expect(link.getAttribute('href')).toBe('/api/v1/models/m1/drafts/d1/files/f1')
    expect(screen.getAllByText(/Mesh · 2,048 bytes/).length).toBe(2)
    expect(screen.getByRole('button', { name: 'Preview parts/gear.stl' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Preview notes.pdf' })).toBeNull()
    expect(screen.getByText(/Not extracted yet/)).toBeTruthy()
    expect(screen.getByText(/10 × 20 × 30\.5 mm, 1,200 triangles, 2 objects/)).toBeTruthy()
    expect(screen.getByText('Extraction failed: Not a mesh')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Retry extraction for bad.obj' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Run extraction for parts/gear.stl' })).toBeTruthy()
    expect(screen.getAllByText('ab'.repeat(32)).length).toBe(4)
  })

  test('shows a load error and reloads', async () => {
    let failing = true
    installFetch(['GET', /\/drafts\/d1\/files$/, () => failing ? problem(500, 'Could not read the draft.') : [stored()]])
    const user = userEvent.setup()
    render(<DraftFiles {...props} />)
    expect((await screen.findByRole('alert')).textContent).toContain('Could not read the draft.')
    failing = false
    await user.click(screen.getByRole('button', { name: 'Reload files' }))
    expect(await screen.findByRole('link', { name: 'parts/gear.stl' })).toBeTruthy()
  })

  test('hands an expired session back to the app', async () => {
    let refreshed = 0
    installFetch(['GET', /\/drafts\/d1\/files$/, () => problem(401, 'Sign in')])
    render(<DraftFiles {...props} refreshSession={async () => { refreshed++ }} />)
    await waitFor(() => expect(refreshed).toBe(1))
  })

  test('uploads chosen files one by one with the path header and reloads the list', async () => {
    let uploaded = false
    const calls = installFetch(['GET', /\/drafts\/d1\/files$/, () => uploaded ? [stored()] : []],
      ['GET', /\/models\/m1$/, () => ({ thumbnailUpdatedAt: null })])
    FakeXhr.outcome = (xhr) => { uploaded = true; xhr.upload.onprogress?.({ lengthComputable: true, loaded: 50, total: 100 }); xhr.finish(201) }
    render(<DraftFiles {...props} />)
    await screen.findByText('Add at least one file to publish.')
    pick('Choose files', new File(['solid'], 'gear.stl'), new File(['v 0 0 0'], 'cube.obj'))
    expect(await screen.findByRole('link', { name: 'parts/gear.stl' })).toBeTruthy()
    expect(calls.filter((call) => call.path.endsWith('/files'))).toHaveLength(2)
    expect(FakeXhr.instances.map((xhr) => xhr.method)).toEqual(['PUT', 'PUT'])
    expect(FakeXhr.instances.map((xhr) => decodeURIComponent(xhr.headers['x-meshary-path']))).toEqual(['gear.stl', 'cube.obj'])
    expect(FakeXhr.instances[0].headers['x-csrf-token']).toBe('token')
    expect(FakeXhr.instances[0].url).toMatch(/\/api\/v1\/models\/m1\/drafts\/d1\/files\/[0-9a-f-]{36}$/)
    expect(FakeXhr.instances[0].body!.get('file')).toBeInstanceOf(File)
    const uploads = screen.getByRole('list', { name: 'Uploads' })
    expect(within(uploads).getAllByText('Uploaded').length).toBe(2)
  })

  test('reports a failed upload with the server message, and retry sends it again', async () => {
    installFetch(list([]))
    FakeXhr.outcome = (xhr) => xhr.finish(415, { detail: 'That file type is not supported.' })
    const user = userEvent.setup()
    render(<DraftFiles {...props} />)
    await screen.findByText('Add at least one file to publish.')
    pick('Choose files', new File(['x'], 'tool.exe'))
    expect((await screen.findByRole('alert')).textContent).toBe('That file type is not supported.')
    FakeXhr.outcome = (xhr) => xhr.finish(201)
    await user.click(screen.getByRole('button', { name: 'Retry upload of tool.exe' }))
    expect(await screen.findByText('Uploaded')).toBeTruthy()
    expect(FakeXhr.instances.length).toBe(2)
  })

  test('reports an interrupted upload and a generic failure', async () => {
    installFetch(list([]))
    FakeXhr.outcome = (xhr) => xhr.onerror?.()
    render(<DraftFiles {...props} />)
    await screen.findByText('Add at least one file to publish.')
    pick('Choose files', new File(['x'], 'a.stl'))
    expect((await screen.findByRole('alert')).textContent).toBe('The upload connection was interrupted. Try again.')
    FakeXhr.outcome = (xhr) => xhr.finish(500)
    await waitFor(() => expect((screen.getByRole('button', { name: 'Retry upload of a.stl' }) as HTMLButtonElement).disabled).toBe(false))
    fireEvent.click(screen.getByRole('button', { name: 'Retry upload of a.stl' }))
    await waitFor(() => expect(screen.getByRole('alert').textContent).toBe('Upload failed. Try again.'))
  })

  test('cancels a running upload and offers a retry', async () => {
    installFetch(list([]))
    FakeXhr.outcome = () => {}
    const user = userEvent.setup()
    render(<DraftFiles {...props} />)
    await screen.findByText('Add at least one file to publish.')
    pick('Choose files', new File(['x'], 'slow.stl'))
    await user.click(await screen.findByRole('button', { name: 'Cancel upload of slow.stl' }))
    expect(await screen.findByText('Upload cancelled in this browser')).toBeTruthy()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Retry upload of slow.stl' })).toBeTruthy())
  })

  test('accepts dropped files', async () => {
    installFetch(list([]))
    render(<DraftFiles {...props} />)
    await screen.findByText('Add at least one file to publish.')
    const dropped = new File(['x'], 'dropped.stl')
    fireEvent.drop(screen.getByRole('region', { name: 'Draft files' }), { dataTransfer: { files: [dropped] } })
    expect(await screen.findByText('Uploaded')).toBeTruthy()
    expect(decodeURIComponent(FakeXhr.instances[0].headers['x-meshary-path'])).toBe('dropped.stl')
  })

  test('saves a chosen thumbnail and reports its version', async () => {
    const versions: number[] = []
    const calls = installFetch(list([]), ['PUT', /\/models\/m1\/thumbnail$/, () => json({ updatedAt: 77 })])
    render(<DraftFiles {...props} thumbnailSaved={(version) => versions.push(version)} />)
    await screen.findByText('Add at least one file to publish.')
    pick('Choose thumbnail PNG (up to 512 × 512 pixels)', new File([new Uint8Array(10)], 'thumb.png', { type: 'image/png' }))
    expect(await screen.findByText('Thumbnail saved.')).toBeTruthy()
    expect(versions).toEqual([77])
    const put = calls.find((call) => call.method === 'PUT')!
    expect(put.headers['content-type']).toBe('image/png')
    expect(put.body).toBe('blob:10')
  })

  test('refuses an oversized thumbnail locally and shows server refusals', async () => {
    const calls = installFetch(list([]), ['PUT', /\/models\/m1\/thumbnail$/, () => problem(400, 'The thumbnail must be a PNG of at most 512 × 512 pixels.')])
    render(<DraftFiles {...props} />)
    await screen.findByText('Add at least one file to publish.')
    pick('Choose thumbnail PNG (up to 512 × 512 pixels)', new File([new Uint8Array(1024 * 1024 + 1)], 'huge.png', { type: 'image/png' }))
    expect((await screen.findByRole('alert')).textContent).toBe('The thumbnail exceeds the 1 MiB size limit.')
    expect(calls.some((call) => call.method === 'PUT')).toBe(false)
    pick('Choose thumbnail PNG (up to 512 × 512 pixels)', new File([new Uint8Array(5)], 'big.png', { type: 'image/png' }))
    await waitFor(() => expect(screen.getByRole('alert').textContent).toBe('The thumbnail must be a PNG of at most 512 × 512 pixels.'))
  })

  test('removes a file after confirmation and reloads the list', async () => {
    let files = [stored(), stored({ id: 'f2', path: 'lid.stl' })]
    const calls = installFetch(['GET', /\/drafts\/d1\/files$/, () => files],
      ['DELETE', /\/files\/f2$/, () => { files = [files[0]]; return empty() }])
    const user = userEvent.setup()
    render(<DraftFiles {...props} />)
    await user.click(await screen.findByRole('button', { name: 'Remove lid.stl' }))
    expect(await screen.findByRole('alertdialog')).toBeTruthy()
    expect(calls.some((call) => call.method === 'DELETE')).toBe(false)
    await user.click(screen.getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Remove lid.stl' })).toBeNull())
    expect(screen.getByRole('button', { name: 'Remove parts/gear.stl' })).toBeTruthy()
    expect(calls.filter((call) => call.method === 'DELETE')).toHaveLength(1)
  })

  test('keeps the file when removal is cancelled, and shows a failed removal', async () => {
    let fail = false
    installFetch(list([stored()]), ['DELETE', /\/files\/f1$/, () => { fail = true; return problem(404, 'The requested file could not be found.') }])
    const user = userEvent.setup()
    render(<DraftFiles {...props} />)
    await user.click(await screen.findByRole('button', { name: 'Remove parts/gear.stl' }))
    await user.click(await screen.findByRole('button', { name: 'Cancel' }))
    expect(fail).toBe(false)
    await user.click(screen.getByRole('button', { name: 'Remove parts/gear.stl' }))
    await user.click(await screen.findByRole('button', { name: 'Remove' }))
    expect((await screen.findByRole('alert')).textContent).toContain('could not be found')
    expect(screen.getByRole('button', { name: 'Remove parts/gear.stl' })).toBeTruthy()
  })

  test('shows the path conflict message for a duplicate upload', async () => {
    FakeXhr.outcome = (xhr) => xhr.finish(409, { detail: 'This draft already has a file at that path.' })
    installFetch(list([]))
    render(<DraftFiles {...props} />)
    pick('Choose files', new File(['x'], 'gear.stl'))
    expect((await screen.findByRole('alert')).textContent).toBe('This draft already has a file at that path.')
  })
})

test('dropping a replacement keeps the path and uses a fresh id without deleting first', async () => {
  const calls = installFetch(list([stored()]))
  const user = userEvent.setup()
  render(<DraftFiles {...props} />)
  const row = (await screen.findByText('parts/gear.stl')).closest('li')!
  fireEvent.drop(row, { dataTransfer: { files: [new File(['new'], 'updated.stl')] } })
  expect(FakeXhr.instances).toHaveLength(0)
  await user.click(await screen.findByRole('button', { name: 'Replace file' }))
  await waitFor(() => expect(FakeXhr.instances).toHaveLength(1))
  const request = FakeXhr.instances[0]
  expect(request.headers['x-meshary-path']).toBe('parts%2Fgear.stl')
  expect(request.headers['x-meshary-replaces']).toBe('f1')
  expect(request.url.endsWith('/f1')).toBe(false)
  expect(calls.some(call => call.method === 'DELETE')).toBe(false)
})

test('wrong formats and cancelled replacements never upload', async () => {
  installFetch(list([stored()]))
  render(<DraftFiles {...props} />)
  await screen.findByText('parts/gear.stl')
  pick('Replace parts/gear.stl', new File(['x'], 'wrong.obj'))
  expect((await screen.findByRole('alert')).textContent).toContain('.stl')
  pick('Replace parts/gear.stl', new File(['x'], 'ok.stl'))
  await userEvent.setup().click(await screen.findByRole('button', { name: 'Cancel' }))
  expect(FakeXhr.instances).toHaveLength(0)
})
