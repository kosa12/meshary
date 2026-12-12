import { describe, expect, test } from 'bun:test'
import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { cacheMesh, cachedMesh } from '../../src/features/viewer/meshCache'
import type { MeshData } from '../../src/features/viewer/meshPreview'
import { AuthApp } from '../../src/app/App'
import { empty, installFetch, json, page, problem } from '../support/fakeApi'

const owner = { id: 'u1', username: 'owner', role: 'ADMIN' }
const member = { id: 'u2', username: 'member', role: 'USER' }

const libraryRoutes = [
  ['GET', /\/models$/, () => page([])],
  ['GET', /\/(collections|tags)$/, () => []],
  ['GET', /\/admin\/accounts$/, () => [{ ...owner, enabled: true }]],
  ['GET', /\/admin\/overview$/, () => ({
    databaseStatus: 'UP', usableDiskBytes: 1024, filesDirectory: '/data/models',
    library: { accounts: 1, models: 0, files: 0, logicalBytes: 0, storedOriginalBytes: 0, unavailableOriginals: 0 },
  })],
] as Parameters<typeof installFetch>

describe('AuthApp', () => {
  test('shows the first-run setup form and creates the administrator', async () => {
    let created = false
    const calls = installFetch(
      ['GET', /\/me$/, () => created ? owner : problem(401, 'Sign in')],
      ['GET', /\/setup$/, () => ({ required: !created })],
      ['POST', /\/setup$/, () => { created = true; return json({}, 201) }],
      ...libraryRoutes,
    )
    const user = userEvent.setup()
    render(<AuthApp />)
    expect(await screen.findByRole('heading', { name: 'Create the administrator account' })).toBeTruthy()
    await user.type(screen.getByLabelText('Username'), 'owner')
    await user.type(screen.getByLabelText('Password'), 'a-long-enough-password')
    await user.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByText('owner')).toBeTruthy()
    const post = calls.find((call) => call.method === 'POST' && call.path.endsWith('/setup'))!
    expect(post.body).toContain('username=owner')
    expect(post.headers['x-csrf-token']).toBe('token')
  })

  test('signs in, reports bad credentials and rate limiting, then signs out', async () => {
    let signedIn = false
    const answers = [401, 429, 400, 204]
    installFetch(
      ['GET', /\/me$/, () => signedIn ? member : problem(401, 'Sign in')],
      ['GET', /\/setup$/, () => ({ required: false })],
      ['POST', /\/auth\/login$/, () => {
        const status = answers.shift()!
        signedIn = status === 204
        return empty(status)
      }],
      ['POST', /\/auth\/logout$/, () => { signedIn = false; return empty() }],
      ...libraryRoutes,
    )
    const user = userEvent.setup()
    render(<AuthApp />)
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeTruthy()
    for (const message of ['The username or password was incorrect.', 'Too many sign-in attempts. Try again in a minute.', 'The request failed. Try again.']) {
      await user.type(screen.getByLabelText('Username'), 'member')
      await user.type(screen.getByLabelText('Password'), 'wrong-password')
      await user.click(screen.getByRole('button', { name: 'Sign in' }))
      expect((await screen.findByRole('alert')).textContent).toBe(message)
    }
    await user.type(screen.getByLabelText('Username'), 'member')
    await user.type(screen.getByLabelText('Password'), 'right-password')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('member')).toBeTruthy()
    expect(screen.queryByRole('heading', { name: 'Storage overview' })).toBeNull()
    expect(screen.queryByRole('heading', { name: 'Manage accounts' })).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Sign out' }))
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeTruthy()
  })

  test('only drops private state after confirmed logout and requests legacy cleanup once', async () => {
    localStorage.removeItem('meshary-legacy-downloads-cleared')
    let attempts = 0
    const calls = installFetch(
      ['GET', /\/me$/, () => member],
      ['POST', /\/auth\/login$/, () => empty()],
      ['POST', /\/auth\/logout$/, () => {
        if (++attempts === 1) return problem(503, 'Unavailable')
        if (attempts === 2) return new Response(null, { status: 204, headers: { 'Clear-Site-Data': '"cache"' } })
        return empty()
      }],
      ...libraryRoutes,
    )
    const user = userEvent.setup()
    render(<AuthApp />)
    const button = await screen.findByRole('button', { name: 'Sign out' })
    cacheMesh('private', { triangles: 1 } as unknown as MeshData)
    await user.click(button)
    expect(await screen.findByText('Could not sign out. Try again.')).toBeTruthy()
    expect(cachedMesh('private')).toBeDefined()
    await user.click(button)
    await screen.findByRole('heading', { name: 'Sign in' })
    expect(cachedMesh('private')).toBeUndefined()
    expect(localStorage.getItem('meshary-signed-in')).toBeNull()
    await user.type(screen.getByLabelText('Username'), 'member')
    await user.type(screen.getByLabelText('Password'), 'fixture-password')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    await user.click(await screen.findByRole('button', { name: 'Sign out' }))
    await screen.findByRole('heading', { name: 'Sign in' })
    expect(calls.filter(c => c.path.endsWith('/logout')).map(c => c.body)).toEqual(['', '', 'legacyCacheCleared=1'])
    expect(calls.filter(c => /\/(me|setup)$/.test(c.path))).toHaveLength(2)
    localStorage.removeItem('meshary-legacy-downloads-cleared')
  })

  test('shows the administrator tools only to administrators', async () => {
    installFetch(['GET', /\/me$/, () => owner], ...libraryRoutes)
    render(<AuthApp />)
    expect(await screen.findByRole('heading', { name: 'Your library' })).toBeTruthy()
    await userEvent.setup().click(screen.getByRole('button', { name: 'Settings' }))
    expect(await screen.findByRole('heading', { name: 'Storage overview' })).toBeTruthy()
    expect(screen.getByRole('heading', { name: 'Manage accounts' })).toBeTruthy()
  })

  test('opens the phone menu, goes to a settings section and closes the menu', async () => {
    installFetch(['GET', /\/me$/, () => owner], ...libraryRoutes)
    const user = userEvent.setup()
    render(<AuthApp />)
    await screen.findByRole('heading', { name: 'Your library' })
    const toggle = screen.getByRole('button', { name: 'Open menu' })
    expect(toggle.getAttribute('aria-expanded')).toBe('false')
    await user.click(toggle)
    expect(toggle.getAttribute('aria-expanded')).toBe('true')
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Close menu' }))
    expect(document.querySelector('main')!.hasAttribute('inert')).toBe(true)
    await user.keyboard('{Escape}')
    expect(toggle.getAttribute('aria-expanded')).toBe('false')
    expect(document.querySelector('main')!.hasAttribute('inert')).toBe(false)
    await user.click(toggle)
    const menu = within(screen.getByRole('navigation', { name: 'Settings sections in the menu' }))
    await user.click(menu.getByRole('button', { name: 'Storage' }))
    expect(screen.getByRole('button', { name: 'Open menu' }).getAttribute('aria-expanded')).toBe('false')
    expect(screen.getByRole('heading', { name: 'Storage overview' })).toBeTruthy()
    expect(screen.getByRole('heading', { name: 'Settings' }).closest('[hidden]')).toBeNull()
  })

  test('keeps the screen and settings section in the address', async () => {
    window.history.replaceState(null, '', '/?view=settings&section=storage')
    installFetch(['GET', /\/me$/, () => owner], ...libraryRoutes)
    const user = userEvent.setup()
    render(<AuthApp />)
    expect(await screen.findByRole('heading', { name: 'Storage overview' })).toBeTruthy()
    expect(screen.getByRole('heading', { name: 'Settings' }).closest('[hidden]')).toBeNull()
    await user.click(within(screen.getByRole('navigation', { name: 'Settings sections' })).getByRole('link', { name: 'Backups' }))
    expect(window.location.search).toBe('?view=settings&section=backups')
    await user.click(screen.getByRole('button', { name: 'Library' }))
    expect(window.location.search).toBe('')
    expect(screen.getByRole('heading', { name: 'Settings', hidden: true }).closest('[hidden]')).not.toBeNull()
    act(() => window.history.back())
    await waitFor(() => expect(screen.getByRole('heading', { name: 'Settings' }).closest('[hidden]')).toBeNull())
  })

  test('lists collections in the phone menu and closes it when one is chosen', async () => {
    installFetch(['GET', /\/me$/, () => owner], ...libraryRoutes.filter(([, path]) => !String(path).includes('collections')),
      ['GET', /\/collections$/, () => [{ id: 'c1', name: 'Shelf', modelCount: 2 }]], ['GET', /\/tags$/, () => []])
    const user = userEvent.setup()
    render(<AuthApp />)
    await screen.findByRole('heading', { name: 'Your library' })
    await user.click(screen.getByRole('button', { name: 'Open menu' }))
    await user.click(within(await screen.findByRole('navigation', { name: 'Collections' })).getByRole('button', { name: /Shelf/ }))
    expect(screen.getByRole('button', { name: 'Open menu' }).getAttribute('aria-expanded')).toBe('false')
  })

  test('says Meshary is unavailable and recovers on retry', async () => {
    let up = false
    installFetch(
      ['GET', /\/me$/, () => up ? member : problem(503, 'down')],
      ...libraryRoutes,
    )
    const user = userEvent.setup()
    render(<AuthApp />)
    expect((await screen.findByRole('alert')).textContent).toContain('Meshary is unavailable')
    up = true
    await user.click(screen.getByRole('button', { name: 'Retry' }))
    expect(await screen.findByText('member')).toBeTruthy()
  })

  test('shows a connection error when the sign-in request cannot be sent', async () => {
    installFetch(['GET', /\/me$/, () => problem(401, 'Sign in')], ['GET', /\/setup$/, () => ({ required: false })])
    const user = userEvent.setup()
    render(<AuthApp />)
    await screen.findByRole('heading', { name: 'Sign in' })
    const original = globalThis.fetch
    globalThis.fetch = (() => Promise.reject(new TypeError('offline'))) as unknown as typeof fetch
    await user.type(screen.getByLabelText('Username'), 'member')
    await user.type(screen.getByLabelText('Password'), 'whatever-password')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    await waitFor(() => expect(screen.getByRole('alert').textContent).toBe('Could not contact Meshary. Try again.'))
    globalThis.fetch = original
  })

  test('draws the app frame while checking a session this browser had, then the app', async () => {
    localStorage.setItem('meshary-signed-in', '1')
    let answer: (response: Response) => void = () => {}
    installFetch(['GET', /\/me$/, () => new Promise<Response>((resolve) => { answer = resolve })] as unknown as Parameters<typeof installFetch>[0],
      ...libraryRoutes)
    const { container } = render(<AuthApp />)
    expect(container.querySelector('.shell[aria-busy="true"]')).toBeTruthy()
    expect(container.querySelector('.auth')).toBeNull()
    answer(json(owner))
    expect(await screen.findByText('owner')).toBeTruthy()
    expect(localStorage.getItem('meshary-signed-in')).toBe('1')
  })

  test('shows no login card while checking for a browser that was not signed in, and forgets the hint when signed out', async () => {
    localStorage.setItem('meshary-signed-in', '1')
    installFetch(['GET', /\/me$/, () => problem(401, 'Sign in')], ['GET', /\/setup$/, () => ({ required: false })])
    render(<AuthApp />)
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeTruthy()
    expect(localStorage.getItem('meshary-signed-in')).toBeNull()
  })
})
