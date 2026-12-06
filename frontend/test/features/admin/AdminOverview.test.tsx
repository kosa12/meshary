import { describe, expect, test } from 'bun:test'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AdminOverview } from '../../../src/features/admin'
import { installFetch, problem } from '../../support/fakeApi'

const overview = (overrides = {}) => ({
  version: '1.2.3', databaseStatus: 'UP', usableDiskBytes: 5 * 1024 ** 3,
  library: { accounts: 3, models: 1234, files: 20, logicalBytes: 1536, storedOriginalBytes: 512, unavailableOriginals: 2 },
  ...overrides,
})

describe('AdminOverview', () => {
  test('shows storage figures with readable units', async () => {
    installFetch(['GET', /\/admin\/overview$/, () => overview()])
    render(<AdminOverview refreshSession={async () => {}} />)
    expect(await screen.findByText('1.2.3')).toBeTruthy()
    expect(screen.getByText('Connected')).toBeTruthy()
    expect(screen.getByText('5 GiB')).toBeTruthy()
    expect(screen.getByText('1.5 KiB')).toBeTruthy()
    expect(screen.getByText('512 B')).toBeTruthy()
    expect(screen.getByText((1234).toLocaleString())).toBeTruthy()
  })

  test('reports unavailable disk space and a degraded database', async () => {
    installFetch(['GET', /\/admin\/overview$/, () => overview({ usableDiskBytes: null, databaseStatus: 'DOWN' })])
    render(<AdminOverview refreshSession={async () => {}} />)
    expect(await screen.findByText('Unavailable')).toBeTruthy()
    expect(screen.getByText('DOWN')).toBeTruthy()
  })

  test('shows an error and recovers with Retry', async () => {
    let failing = true
    installFetch(['GET', /\/admin\/overview$/, () => failing ? problem(500, 'Statistics are unavailable.') : overview()])
    const user = userEvent.setup()
    render(<AdminOverview refreshSession={async () => {}} />)
    expect((await screen.findByRole('alert')).textContent).toBe('Statistics are unavailable.')
    failing = false
    await user.click(screen.getByRole('button', { name: 'Retry' }))
    expect(await screen.findByText('1.2.3')).toBeTruthy()
    expect(screen.queryByRole('alert')).toBeNull()
    expect(screen.getByRole('button', { name: 'Refresh overview' })).toBeTruthy()
  })

  test('hands an expired session back to the app', async () => {
    let refreshed = 0
    installFetch(['GET', /\/admin\/overview$/, () => problem(401, 'Sign in')])
    render(<AdminOverview refreshSession={async () => { refreshed++ }} />)
    await waitFor(() => expect(refreshed).toBe(1))
  })
})
