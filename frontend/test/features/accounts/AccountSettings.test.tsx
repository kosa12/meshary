import { describe, expect, test } from 'bun:test'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AccountSettings } from '../../../src/features/accounts'
import { empty, installFetch, problem } from '../../support/fakeApi'

const admin = { id: 'a1', username: 'owner', role: 'ADMIN' as const }
const accounts = [
  { ...admin, enabled: true },
  { id: 'a2', username: 'member', role: 'USER', enabled: true },
  { id: 'a3', username: 'sleeper', role: 'USER', enabled: false },
]
const noRefresh = async () => {}

describe('AccountSettings', () => {
  test('lets a regular user change their own password and refreshes the session', async () => {
    let refreshed = 0
    const calls = installFetch(['POST', /\/me\/password$/, () => empty()])
    const user = userEvent.setup()
    render(<AccountSettings user={{ id: 'u', username: 'member', role: 'USER' }} refreshSession={async () => { refreshed++ }} />)
    expect(screen.getByText('Role').nextElementSibling!.textContent).toBe('User')
    expect(screen.queryByRole('heading', { name: 'Manage accounts' })).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Change password' }))
    await user.type(screen.getByLabelText('Current password'), 'old-password-value')
    await user.type(screen.getByLabelText('New password'), 'new-password-value')
    await user.type(screen.getByLabelText('Confirm new password'), 'new-password-value')
    await user.click(within(document.querySelector('dialog')!).getByRole('button', { name: 'Change password' }))
    expect((await screen.findByRole('status')).textContent).toBe('Password changed.')
    expect(refreshed).toBe(1)
    expect(calls.some((call) => call.path === '/api/v1/admin/accounts')).toBe(false)
    expect(calls.at(-1)!.body).toContain('currentPassword=old-password-value')
    expect(calls.at(-1)!.body).not.toContain('confirm')
  })

  test('shows the server message when the password change is refused', async () => {
    installFetch(['POST', /\/me\/password$/, () => problem(400, 'The current password is incorrect.')])
    const user = userEvent.setup()
    render(<AccountSettings user={{ id: 'u', username: 'member', role: 'USER' }} refreshSession={noRefresh} />)
    await user.click(screen.getByRole('button', { name: 'Change password' }))
    await user.type(screen.getByLabelText('Current password'), 'wrong-password-1')
    await user.type(screen.getByLabelText('New password'), 'new-password-value')
    await user.type(screen.getByLabelText('Confirm new password'), 'new-password-value')
    await user.click(within(document.querySelector('dialog')!).getByRole('button', { name: 'Change password' }))
    expect((await screen.findByRole('alert')).textContent).toBe('The current password is incorrect.')
  })

  test('lists accounts for administrators and offers actions only on other accounts', async () => {
    installFetch(['GET', /\/admin\/accounts$/, () => accounts])
    render(<AccountSettings user={admin} refreshSession={noRefresh} />)
    expect(await screen.findByRole('heading', { name: 'owner (you)' })).toBeTruthy()
    const mine = screen.getByRole('heading', { name: 'owner (you)' }).closest('article')!
    expect(within(mine).queryByRole('button', { name: /Disable|Enable|Reset/ })).toBeNull()
    const sleeper = screen.getByRole('heading', { name: 'sleeper' }).closest('article')!
    expect(within(sleeper).getByText('Disabled')).toBeTruthy()
    expect(within(sleeper).getByRole('button', { name: 'Enable account' })).toBeTruthy()
    expect(within(screen.getByRole('heading', { name: 'member' }).closest('article')!).getByRole('button', { name: 'Disable account' })).toBeTruthy()
  })

  test('creates, disables and resets accounts, reloading the list each time', async () => {
    const calls = installFetch(
      ['GET', /\/admin\/accounts$/, () => accounts],
      ['POST', /\/admin\/accounts$/, () => empty(201)],
      ['POST', /\/admin\/accounts\/a2\/enabled$/, () => empty()],
      ['POST', /\/admin\/accounts\/a2\/password$/, () => empty()],
    )
    const user = userEvent.setup()
    render(<AccountSettings user={admin} refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'member' })

    await user.click(screen.getByRole('button', { name: 'Create account' }))
    await user.type(screen.getByLabelText('Username'), 'newbie')
    await user.type(screen.getByLabelText('Password'), 'a-long-enough-password')
    await user.type(screen.getByLabelText('Confirm password'), 'a-long-enough-password')
    await user.selectOptions(screen.getByLabelText('Role'), 'ADMIN')
    await user.click(within(document.querySelector('dialog')!).getByRole('button', { name: 'Create account' }))
    expect((await screen.findByRole('status')).textContent).toBe('Account created.')
    expect(calls.find((call) => call.method === 'POST' && call.path.endsWith('/admin/accounts'))!.body).toContain('role=ADMIN')

    const member = screen.getByRole('heading', { name: 'member' }).closest('article')!
    await user.click(within(member).getByRole('button', { name: 'Disable account' }))
    expect((await screen.findByText('Account disabled.'))).toBeTruthy()
    expect(calls.find((call) => call.path.endsWith('/a2/enabled'))!.body).toBe('enabled=false')

    await user.click(within(member).getByRole('button', { name: 'Edit member' }))
    await user.type(screen.getByLabelText('New password'), 'another-long-password')
    await user.type(screen.getByLabelText('Confirm new password'), 'another-long-password')
    await user.click(within(document.querySelector('dialog')!).getByRole('button', { name: 'Reset password' }))
    expect(await screen.findByText('Password reset.')).toBeTruthy()
    expect(calls.filter((call) => call.method === 'GET' && call.path.endsWith('/admin/accounts')).length).toBeGreaterThanOrEqual(4)
  })

  test('renames an account from its edit drawer and refreshes the session', async () => {
    let refreshed = 0
    const calls = installFetch(
      ['GET', /\/admin\/accounts$/, () => accounts],
      ['POST', /\/admin\/accounts\/a2\/username$/, () => empty()],
      ['POST', /\/admin\/accounts\/a1\/username$/, () => problem(409, 'That username is already in use.')],
    )
    const user = userEvent.setup()
    render(<AccountSettings user={admin} refreshSession={async () => { refreshed++ }} />)
    const row = (await screen.findByRole('heading', { name: 'member' })).closest('article')!
    await user.click(within(row).getByRole('button', { name: 'Edit member' }))
    const drawer = within(document.querySelector('dialog')!)
    await user.clear(drawer.getByLabelText('Username'))
    await user.type(drawer.getByLabelText('Username'), 'renamed')
    await user.click(drawer.getByRole('button', { name: 'Save username' }))
    expect(await screen.findByText('Username changed.')).toBeTruthy()
    expect(calls.find((call) => call.path.endsWith('/a2/username'))!.body).toBe('username=renamed')
    expect(document.querySelector('dialog')).toBeNull()
    await waitFor(() => expect(refreshed).toBeGreaterThan(0))

    await user.click(screen.getByRole('button', { name: 'Edit owner' }))
    expect(screen.getByLabelText('Current password')).toBeTruthy()
    await user.click(within(document.querySelector('dialog')!).getByRole('button', { name: 'Save username' }))
    expect((await screen.findByRole('alert')).textContent).toBe('That username is already in use.')
  })

  test('shows storage use and saves a quota in GiB from the edit drawer', async () => {
    const GIB = 1024 ** 3
    const withUsage = [{ ...admin, enabled: true, usedBytes: 1536, quotaBytes: null },
      { id: 'a2', username: 'member', role: 'USER', enabled: true, usedBytes: GIB, quotaBytes: 2 * GIB }]
    const calls = installFetch(
      ['GET', /\/admin\/accounts$/, () => withUsage],
      ['GET', /\/me\/storage$/, () => ({ usedBytes: 1536, quotaBytes: null })],
      ['POST', /\/admin\/accounts\/a2\/quota$/, () => empty()],
    )
    const user = userEvent.setup()
    render(<AccountSettings user={admin} refreshSession={noRefresh} />)
    expect(await screen.findByText('1 GiB of 2 GiB')).toBeTruthy()
    expect(screen.getAllByText('1.5 KiB used').length).toBe(2)

    await user.click(screen.getByRole('button', { name: 'Edit member' }))
    const drawer = within(document.querySelector('dialog')!)
    const field = drawer.getByLabelText('Storage quota (GiB)') as HTMLInputElement
    expect(field.value).toBe('2')
    await user.clear(field)
    await user.type(field, '0.5')
    await user.click(drawer.getByRole('button', { name: 'Save quota' }))
    expect(await screen.findByText('Storage quota saved.')).toBeTruthy()
    expect(calls.find((call) => call.path.endsWith('/a2/quota'))!.body).toBe(`quotaBytes=${GIB / 2}`)
  })

  test('refuses to send a password change or a new account when the two passwords differ', async () => {
    const calls = installFetch(['GET', /\/admin\/accounts$/, () => accounts])
    const user = userEvent.setup()
    render(<AccountSettings user={admin} refreshSession={noRefresh} />)
    await screen.findByRole('heading', { name: 'member' })

    await user.click(screen.getByRole('button', { name: 'Change password' }))
    await user.type(screen.getByLabelText('Current password'), 'old-password-value')
    await user.type(screen.getByLabelText('New password'), 'new-password-value')
    await user.type(screen.getByLabelText('Confirm new password'), 'different-password')
    await user.click(within(document.querySelector('dialog')!).getByRole('button', { name: 'Change password' }))
    expect((await screen.findByRole('alert')).textContent).toBe('The two passwords do not match.')

    await user.click(screen.getByRole('button', { name: 'Create account' }))
    await user.type(screen.getByLabelText('Username'), 'newbie')
    await user.type(screen.getByLabelText('Password'), 'a-long-enough-password')
    await user.type(screen.getByLabelText('Confirm password'), 'a-long-enough-passwore')
    await user.click(within(document.querySelector('dialog')!).getByRole('button', { name: 'Create account' }))
    await waitFor(() => expect(screen.getByRole('alert').textContent).toBe('The two passwords do not match.'))
    expect(calls.some((call) => call.method === 'POST')).toBe(false)
  })

  test('reports a failed account list and retries', async () => {
    let failing = true
    installFetch(['GET', /\/admin\/accounts$/, () => failing ? problem(500, 'Storage is unavailable.') : accounts])
    const user = userEvent.setup()
    render(<AccountSettings user={admin} refreshSession={noRefresh} />)
    expect((await screen.findByRole('alert')).textContent).toContain('Storage is unavailable.')
    failing = false
    await user.click(screen.getByRole('button', { name: 'Retry' }))
    expect(await screen.findByRole('heading', { name: 'member' })).toBeTruthy()
  })

  test('asks the app to refresh the session when the list is unauthorized', async () => {
    let refreshed = 0
    installFetch(['GET', /\/admin\/accounts$/, () => problem(401, 'Sign in')])
    render(<AccountSettings user={admin} refreshSession={async () => { refreshed++ }} />)
    await screen.findByText('Manage accounts')
    await waitFor(() => expect(refreshed).toBe(1))
  })
})

describe('AccountSettings appearance', () => {
  test('switches the theme at once and remembers it in the browser', async () => {
    localStorage.clear()
    installFetch(['GET', /\/me\/storage$/, () => ({ usedBytes: 0, quotaBytes: null })])
    const user = userEvent.setup()
    render(<AccountSettings user={{ ...admin, role: 'USER' }} refreshSession={noRefresh} />)
    await user.click(screen.getByRole('button', { name: /Appearance/ }))
    await user.click(screen.getByRole('radio', { name: 'Dark' }))
    expect(document.documentElement.dataset.theme).toBe('dark')
    expect(localStorage.getItem('meshary-theme')).toBe('dark')
    await user.click(screen.getByRole('radio', { name: 'Light' }))
    expect(document.documentElement.dataset.theme).toBe('light')
    await user.click(screen.getByRole('radio', { name: 'Same as device' }))
    expect(localStorage.getItem('meshary-theme')).toBeNull()
  })
})
