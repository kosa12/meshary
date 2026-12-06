import { describe, expect, test } from 'bun:test'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AdminOverview } from '../../../src/features/admin'
import { installFetch, problem } from '../../support/fakeApi'

const overview = (overrides = {}) => ({
  databaseStatus: 'UP', usableDiskBytes: 5 * 1024 ** 3, filesDirectory: '/data/models',
  library: { accounts: 3, models: 1234, files: 20, logicalBytes: 1536, storedOriginalBytes: 512, unavailableOriginals: 2 },
  ...overrides,
})

describe('AdminOverview', () => {
  test('shows storage figures with readable units', async () => {
    installFetch(['GET', /\/admin\/overview$/, () => overview()])
    render(<AdminOverview refreshSession={async () => {}} />)
    expect(await screen.findByText('/data/models')).toBeTruthy()
    expect(screen.getByText('Connected')).toBeTruthy()
    expect(screen.getByText('5 GiB')).toBeTruthy()
    expect(screen.getByText('/data/models')).toBeTruthy()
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
    expect(await screen.findByText('/data/models')).toBeTruthy()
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

describe('AdminOverview cleanup', () => {
  test('removes unused files, reports what was freed and reloads the figures', async () => {
    const calls = installFetch(
      ['GET', /\/admin\/overview$/, () => overview()],
      ['POST', /\/admin\/storage\/cleanup$/, () => ({ files: 2, bytes: 3 * 1024 ** 2, failures: 0 })],
    )
    const user = userEvent.setup()
    render(<AdminOverview refreshSession={async () => {}} />)
    await screen.findByText('/data/models')
    await user.click(screen.getByRole('button', { name: 'Clean up unused files' }))
    expect(await screen.findByText('Removed 2 unused files, freeing 3 MiB.')).toBeTruthy()
    expect(calls.filter((call) => call.method === 'GET' && call.path.endsWith('/admin/overview')).length).toBe(2)
  })

  test('says so when there is nothing to remove and shows failures as an error', async () => {
    let reply = { files: 0, bytes: 0, failures: 0 }
    installFetch(['GET', /\/admin\/overview$/, () => overview()], ['POST', /\/admin\/storage\/cleanup$/, () => reply])
    const user = userEvent.setup()
    render(<AdminOverview refreshSession={async () => {}} />)
    await screen.findByText('/data/models')
    await user.click(screen.getByRole('button', { name: 'Clean up unused files' }))
    expect(await screen.findByText('Nothing to clean up.')).toBeTruthy()
    reply = { files: 1, bytes: 10, failures: 2 }
    await user.click(screen.getByRole('button', { name: 'Clean up unused files' }))
    expect((await screen.findByRole('alert')).textContent).toContain('2 could not be removed')
  })
})
