import { beforeEach, afterEach, describe, expect, test } from 'bun:test'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { RevisionHistory } from '../../../src/features/revisions'
import { empty, installFetch, json, problem } from '../../support/fakeApi'

const revision = (sequence: number, overrides: Record<string, unknown> = {}) => ({
  id: `r${sequence}`, sequence, changelog: null, publishedAt: 1_700_000_000_000 + sequence, fileCount: sequence, current: false, ...overrides,
})
const file = (id: string, path: string) => ({
  id, path, sizeBytes: 2048, kind: 'MESH', createdAt: 1, format: 'stl', sha256: 'ab'.repeat(32), metadata: null,
})
const setup = (extra: Parameters<typeof installFetch> = [] as never, options: { changed?: () => void; refresh?: () => Promise<void> } = {}) => {
  const state = { closed: 0, changed: 0, refreshed: 0 }
  render(<RevisionHistory modelId="m1" title="Gear" close={() => { state.closed++ }}
    changed={options.changed ?? (() => { state.changed++ })}
    refreshSession={options.refresh ?? (async () => { state.refreshed++ })} />)
  return state
}

describe('RevisionHistory', () => {
  // The test DOM has no layout. Report observed history rows as visible.
  const Observer = globalThis.IntersectionObserver
  beforeEach(() => {
    globalThis.IntersectionObserver = class extends Observer {
      constructor(private readonly callback: IntersectionObserverCallback) { super(callback) }
      override observe(target: Element) {
        this.callback([{ target, isIntersecting: true } as IntersectionObserverEntry], this)
      }
    }
  })
  afterEach(() => { globalThis.IntersectionObserver = Observer })

  test('lists revisions newest first with changelog, file count and the current marker', async () => {
    installFetch(['GET', /\/revisions$/, () => [revision(2, { current: true, changelog: 'New lid' }), revision(1)]])
    setup()
    const list = await screen.findByRole('list', { name: 'Revisions' })
    const items = within(list).getAllByRole('listitem')
    expect(items).toHaveLength(2)
    expect(items[0].textContent).toContain('r2')
    expect(items[0].textContent).toContain('(current)')
    expect(items[0].textContent).toContain('New lid')
    expect(items[0].textContent).toContain('2 files')
    expect(items[1].textContent).toContain('1 file')
    expect(screen.queryByRole('button', { name: 'Make r2 current' })).toBeNull()
    expect(screen.getByRole('button', { name: 'Make r1 current' })).toBeTruthy()
  })

  test('lists changes inline, links removed files to the previous publication and reuses file lists', async () => {
    const gear = file('g', 'gear.stl')
    const calls = installFetch(['GET', /\/revisions$/, () => [revision(3), revision(2), revision(1, { current: true })]],
      ['GET', /r1\/files$/, () => [gear]],
      ['GET', /r2\/files$/, () => [gear, file('lid', 'lid.stl')]],
      ['GET', /r3\/files$/, () => [{ ...gear, id: 'new', sha256: 'changed' }, file('nut', 'nut.stl')]])
    setup()
    const latest = within(await screen.findByRole('group', { name: 'Files in r3' }))
    expect(await latest.findByText('Changed')).toBeTruthy()
    expect(latest.getByText('Added')).toBeTruthy()
    expect(latest.getByText('Removed')).toBeTruthy()
    expect(latest.getByText('View 3D')).toBeTruthy()
    expect(latest.getByText('lid.stl').getAttribute('href')).toBe('/api/v1/models/m1/revisions/r2/files/lid')
    expect(latest.getByText('gear.stl').getAttribute('href')).toBe('/api/v1/models/m1/revisions/r3/files/new')
    expect(screen.getByText('1 unchanged')).toBeTruthy()
    expect(within(screen.getByRole('group', { name: 'Files in r1' })).getByText('Added')).toBeTruthy()
    expect(screen.queryByText(/^(Compare|Show files)$/)).toBeNull()
    expect(screen.queryByRole('combobox')).toBeNull()
    expect(screen.queryByText(/Changes since/)).toBeNull()
    expect(calls.filter(call => call.path.endsWith('/files'))).toHaveLength(3)
  })

  test('retries a failed file list without closing history', async () => {
    let tries = 0
    installFetch(['GET', /\/revisions$/, () => [revision(1)]],
      ['GET', /r1\/files$/, () => tries++ ? [file('g', 'gear.stl')] : problem(500, 'Unavailable')])
    setup()
    await userEvent.setup().click(await screen.findByText('Retry'))
    expect(await screen.findByText('gear.stl')).toBeTruthy()
  })

  test('makes an earlier revision current, reloads, and tells the library', async () => {
    let current = 'r2'
    const calls = installFetch(
      ['GET', /\/revisions$/, () => [revision(2, { current: current === 'r2' }), revision(1, { current: current === 'r1' })]],
      ['PUT', /\/revisions\/r1\/current$/, () => { current = 'r1'; return empty() }])
    const user = userEvent.setup()
    const state = setup()
    await user.click(await screen.findByRole('button', { name: 'Make r1 current' }))
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Make r1 current' })).toBeNull())
    expect(screen.getByRole('button', { name: 'Make r2 current' })).toBeTruthy()
    expect(state.changed).toBe(1)
    expect(calls.filter((call) => call.method === 'PUT')).toHaveLength(1)
  })

  test('shows an empty state and closes', async () => {
    installFetch(['GET', /\/revisions$/, () => []])
    const user = userEvent.setup()
    const state = setup()
    expect(await screen.findByText('This model has no published revisions yet.')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Close history' }))
    expect(state.closed).toBe(1)
  })

  test('reports a load failure', async () => {
    installFetch(['GET', /\/revisions$/, () => problem(500, 'Storage is unavailable.')])
    setup()
    expect((await screen.findByRole('alert')).textContent).toBe('Storage is unavailable.')
  })

  test('reports a failed change of the current revision without telling the library', async () => {
    installFetch(['GET', /\/revisions$/, () => [revision(2, { current: true }), revision(1)]],
      ['GET', /\/files$/, () => []], ['PUT', /\/current$/, () => problem(404, 'The requested published revision could not be found.')])
    const user = userEvent.setup()
    const state = setup()
    await user.click(await screen.findByRole('button', { name: 'Make r1 current' }))
    expect((await screen.findByRole('alert')).textContent).toContain('could not be found')
    expect(state.changed).toBe(0)
  })

  test('hands an expired session back to the app', async () => {
    installFetch(['GET', /\/revisions$/, () => problem(401, 'Sign in')])
    const state = setup()
    await waitFor(() => expect(state.refreshed).toBe(1))
  })
})
