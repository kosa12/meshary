import { describe, expect, test } from 'bun:test'
import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Appearance } from '../../../src/features/appearance/Appearance'
import { empty, installFetch, problem } from '../../support/fakeApi'

const member = { id: 'u', username: 'member', role: 'USER' as const, meshColor: '#fbfcfb' }
const noRefresh = async () => {}

describe('Appearance', () => {
  test('switches the theme at once and remembers it in the browser', async () => {
    localStorage.clear()
    const user = userEvent.setup()
    render(<Appearance user={member} refreshSession={noRefresh} />)
    await user.click(screen.getByRole('radio', { name: 'Dark' }))
    expect(document.documentElement.dataset.theme).toBe('dark')
    expect(localStorage.getItem('meshary-theme')).toBe('dark')
    await user.click(screen.getByRole('radio', { name: 'Light' }))
    expect(document.documentElement.dataset.theme).toBe('light')
    await user.click(screen.getByRole('radio', { name: 'Same as device' }))
    expect(localStorage.getItem('meshary-theme')).toBeNull()
  })

  test("saves the account's default model color and refreshes the session", async () => {
    let refreshed = 0
    const calls = installFetch(['POST', /\/me\/mesh-color$/, () => empty()])
    const user = userEvent.setup()
    render(<Appearance user={member} refreshSession={async () => { refreshed++ }} />)
    expect((screen.getByRole('button', { name: 'Save color' }) as HTMLButtonElement).disabled).toBe(true)
    fireEvent.change(screen.getByLabelText('Model color'), { target: { value: '#336699' } })
    await user.click(screen.getByRole('button', { name: 'Save color' }))
    expect((await screen.findByRole('status')).textContent).toBe('Model color saved.')
    expect(calls.at(-1)!.body).toBe('color=%23336699')
    expect(refreshed).toBe(1)
  })

  test('says so when the model color could not be saved', async () => {
    installFetch(['POST', /\/me\/mesh-color$/, () => problem(400, 'Use a color in the form #rrggbb')])
    const user = userEvent.setup()
    render(<Appearance user={{ ...member, meshColor: '#336699' }} refreshSession={noRefresh} />)
    await user.click(screen.getByRole('button', { name: 'Reset to default' }))
    expect((await screen.findByRole('alert')).textContent).toBe('Could not save the model color. Try again.')
  })
})
