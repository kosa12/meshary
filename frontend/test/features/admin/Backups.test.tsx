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

  test('asks for the word RESTORE, shows the progress and reloads once Meshary is back', async () => {
    let calls = 0
    const phases = [
      configured,
      { ...configured, restore: { phase: 'VERIFYING', backup: configured.backups[0].name, message: 'Checking the files…', done: 2, total: 3 } },
      { ...configured, restore: { phase: 'RESTARTING', backup: configured.backups[0].name, message: 'The backup is sound. Meshary is restarting to restore it…', done: 0, total: 0 } },
      { ...configured, lastRestore: { backup: configured.backups[0].name, at: '2026-12-06T11:00:00Z', succeeded: true, message: 'The library was restored.' } },
    ]
    const recorded = installFetch(
      ['GET', /\/admin\/backups$/, () => phases[Math.min(calls++, phases.length - 1)]],
      ['POST', /\/restore$/, () => json({}, 202)])
    let reloaded = 0
    const user = userEvent.setup()
    render(<Backups refreshSession={noRefresh} reload={() => { reloaded++ }} />)
    await user.click(await screen.findByRole('button', { name: /Restore…/ }))
    const dialog = within(document.querySelector('dialog')!)
    expect(dialog.getByText(/Meshary checks every file/)).toBeTruthy()
    await user.type(dialog.getByLabelText('Type RESTORE to confirm'), 'RESTORE')
    await user.click(dialog.getByRole('button', { name: 'Restore and restart' }))
    const post = recorded.find((call) => call.method === 'POST')!
    expect(post.path).toBe(`/api/v1/admin/backups/${configured.backups[0].name}/restore`)
    expect(post.body).toBe('confirm=RESTORE')
    expect(await screen.findByText(/Checking the files… 2 of 3 files/)).toBeTruthy()
    expect(await screen.findByText(/Meshary is restarting to restore it/, {}, { timeout: 4000 })).toBeTruthy()
    expect((screen.getByRole('button', { name: /Restore…/ }) as HTMLButtonElement).disabled).toBe(true)
    await waitFor(() => expect(reloaded).toBe(1), { timeout: 4000 })
  })

  test('shows why a restore was refused and how the last one ended', async () => {
    installFetch(['GET', /\/admin\/backups$/, () => ({
      ...configured,
      restore: { phase: 'FAILED', backup: configured.backups[0].name, message: '1 files in this backup are missing or damaged. Nothing was changed.', done: 0, total: 0 },
      lastRestore: { backup: configured.backups[0].name, at: '2026-12-06T11:00:00Z', succeeded: true, message: 'The library was restored.' },
    })])
    render(<Backups refreshSession={noRefresh} />)
    expect((await screen.findByRole('alert')).textContent).toContain('missing or damaged. Nothing was changed.')
    expect(screen.queryByText(/Last restore/)).toBeNull()
  })

  test('says how the last restore ended', async () => {
    installFetch(['GET', /\/admin\/backups$/, () => ({
      ...configured, lastRestore: { backup: configured.backups[0].name, at: '2026-12-06T11:00:00Z', succeeded: true, message: 'The library was restored.' },
    })])
    render(<Backups refreshSession={noRefresh} />)
    expect(await screen.findByText(/Last restore \(.*\): The library was restored\./)).toBeTruthy()
  })
})
