import { describe, expect, test } from 'bun:test'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Backups } from '../../../src/features/admin'
import { installFetch, json, problem } from '../../support/fakeApi'

const noRefresh = async () => {}
const idle = { directory: null, directoryProblem: null, running: false, last: null, backups: [] }
const configured = {
  directory: '/backups', directoryProblem: null, running: false, last: null,
  backups: [{ name: 'meshary-backup-20261206-101500', createdAt: '2026-12-06T10:15:00Z', files: 3, bytes: 2048, problemFiles: 0 }],
}

describe('Backups', () => {
  test('asks for a folder first and cannot back up until one is set', async () => {
    installFetch(['GET', /\/admin\/backups$/, () => idle])
    render(<Backups refreshSession={noRefresh} />)
    expect(await screen.findByText('Not set')).toBeTruthy()
    expect(screen.getByText('None yet')).toBeTruthy()
    expect((screen.getByRole('button', { name: /Back up now/ }) as HTMLButtonElement).disabled).toBe(true)
  })

  test('saves the folder the administrator typed', async () => {
    const calls = installFetch(['GET', /\/admin\/backups$/, () => idle], ['PUT', /\/admin\/backups\/directory$/, () => configured])
    const user = userEvent.setup()
    render(<Backups refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('button', { name: /Change backup folder/ }))
    await user.type(screen.getByLabelText('Folder path'), '/backups')
    await user.click(within(document.querySelector('dialog')!).getByRole('button', { name: 'Save backup folder' }))
    expect((await screen.findByRole('status')).textContent).toBe('Backup folder saved.')
    expect(calls.at(-1)!.body).toBe('directory=%2Fbackups')
    expect(await screen.findByText('/backups')).toBeTruthy()
  })

  test('shows the server\'s reason when the folder is refused', async () => {
    installFetch(['GET', /\/admin\/backups$/, () => idle],
      ['PUT', /\/admin\/backups\/directory$/, () => problem(400, 'That folder does not exist.')])
    const user = userEvent.setup()
    render(<Backups refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('button', { name: /Change backup folder/ }))
    await user.type(screen.getByLabelText('Folder path'), '/nope')
    await user.click(within(document.querySelector('dialog')!).getByRole('button', { name: 'Save backup folder' }))
    expect((await screen.findByRole('alert')).textContent).toBe('That folder does not exist.')
  })

  test('starts a backup, waits for it and lists the result', async () => {
    let finished = false
    const calls = installFetch(
      ['GET', /\/admin\/backups$/, () => finished
        ? { ...configured, last: { finishedAt: '2026-12-06T10:16:00Z', succeeded: true, message: 'Backup complete: 3 files.' } }
        : configured],
      ['POST', /\/admin\/backups$/, () => { finished = true; return json({}, 202) }])
    const user = userEvent.setup()
    render(<Backups refreshSession={noRefresh} />)
    expect(await screen.findByText(/, 3 files, 2 KiB/)).toBeTruthy()
    await user.click(screen.getByRole('button', { name: /Back up now/ }))
    await waitFor(() => expect(screen.getByText('Backup complete: 3 files.')).toBeTruthy())
    expect(calls.some((call) => call.method === 'POST')).toBe(true)
  })

  test('warns when a backup left files out', async () => {
    installFetch(['GET', /\/admin\/backups$/, () => ({
      ...configured, last: { finishedAt: '2026-12-06T10:16:00Z', succeeded: true, message: 'Backup finished, but 1 files were missing or damaged and are not in it.' },
    })])
    render(<Backups refreshSession={noRefresh} />)
    expect((await screen.findByRole('alert')).textContent).toContain('missing or damaged')
  })

  test('turns on a schedule with a cron expression and a retention count', async () => {
    const scheduled = {
      ...configured,
      schedule: { enabled: true, cron: '0 3 * * *', keep: 5, nextRun: '2026-12-07T03:00:00Z', timeZone: 'UTC' },
    }
    const calls = installFetch(['GET', /\/admin\/backups$/, () => ({ ...configured, schedule: { enabled: false, cron: null, keep: null, nextRun: null, timeZone: 'UTC' } })],
      ['PUT', /\/admin\/backups\/schedule$/, () => scheduled])
    const user = userEvent.setup()
    render(<Backups refreshSession={noRefresh} />)
    expect(await screen.findByText('Off')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: /Schedule and retention/ }))
    const dialog = within(document.querySelector('dialog')!)
    await user.click(dialog.getByRole('checkbox', { name: 'Back up automatically' }))
    await user.type(dialog.getByLabelText('Cron expression'), '0 3 * * *')
    await user.type(dialog.getByLabelText('Keep the newest'), '5')
    await user.click(dialog.getByRole('button', { name: 'Save schedule' }))
    expect((await screen.findByRole('status')).textContent).toBe('Backup schedule saved.')
    expect(calls.at(-1)!.body).toBe('enabled=true&cron=0+3+*+*+*&keep=5')
    expect(await screen.findByText(/0 3 \* \* \*, next .*\(UTC\)/)).toBeTruthy()
    expect(screen.getByText('The newest 5')).toBeTruthy()
  })

  test('shows the server\'s reason when the schedule is refused', async () => {
    installFetch(['GET', /\/admin\/backups$/, () => configured],
      ['PUT', /\/admin\/backups\/schedule$/, () => problem(400, 'Backups must be at least 15 minutes apart.')])
    const user = userEvent.setup()
    render(<Backups refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('button', { name: /Schedule and retention/ }))
    const dialog = within(document.querySelector('dialog')!)
    await user.type(dialog.getByLabelText('Cron expression'), '* * * * *')
    await user.click(dialog.getByRole('button', { name: 'Save schedule' }))
    expect((await screen.findByRole('alert')).textContent).toBe('Backups must be at least 15 minutes apart.')
  })
})
