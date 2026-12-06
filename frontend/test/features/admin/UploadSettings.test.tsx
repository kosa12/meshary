import { describe, expect, test } from 'bun:test'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { UploadSettings } from '../../../src/features/admin/UploadSettings'
import { installFetch, problem } from '../../support/fakeApi'

const formats = ['stl', 'obj', 'pdf'].map((extension) => ({ extension, kind: extension === 'pdf' ? 'DOCUMENT' : 'MESH', permitted: true }))
const settings = (overrides = {}) => ({ maxFileBytes: 256 * 1024 ** 2, ceilingBytes: 256 * 1024 ** 2, custom: false, formats, ...overrides })

describe('UploadSettings', () => {
  test('shows the current limit and saves a new limit and file types', async () => {
    const calls = installFetch(
      ['GET', /\/admin\/settings\/uploads$/, () => settings()],
      ['PUT', /\/admin\/settings\/uploads$/, () => settings({ maxFileBytes: 8 * 1024 ** 2, custom: true, formats: formats.map((f) => ({ ...f, permitted: f.extension !== 'pdf' })) })],
    )
    const user = userEvent.setup()
    render(<UploadSettings refreshSession={async () => {}} />)
    expect(await screen.findByText('256 MiB (default)')).toBeTruthy()
    expect(screen.getByText('All')).toBeTruthy()

    await user.click(screen.getByRole('button', { name: 'Change upload limits' }))
    const drawer = within(document.querySelector('dialog')!)
    await user.type(drawer.getByLabelText('Largest file (MiB)'), '8')
    await user.click(drawer.getByLabelText('PDF'))
    await user.click(drawer.getByRole('button', { name: 'Save upload settings' }))

    expect(await screen.findByText('Upload settings saved.')).toBeTruthy()
    const body = calls.find((call) => call.method === 'PUT')!.body
    expect(body).toContain(`maxFileBytes=${8 * 1024 ** 2}`)
    expect(body).toContain('formats=stl&formats=obj')
    expect(body).not.toContain('pdf')
    expect(document.querySelector('dialog')).toBeNull()
    expect(screen.getByText('8 MiB')).toBeTruthy()
    expect(screen.getByText('STL, OBJ')).toBeTruthy()
  })

  test('keeps the drawer open and shows the server message when saving is refused', async () => {
    installFetch(
      ['GET', /\/admin\/settings\/uploads$/, () => settings()],
      ['PUT', /\/admin\/settings\/uploads$/, () => problem(400, 'Allow at least one file type.')],
    )
    const user = userEvent.setup()
    render(<UploadSettings refreshSession={async () => {}} />)
    await user.click(await screen.findByRole('button', { name: 'Change upload limits' }))
    const drawer = within(document.querySelector('dialog')!)
    for (const box of drawer.getAllByRole('checkbox')) await user.click(box)
    await user.click(drawer.getByRole('button', { name: 'Save upload settings' }))
    expect((await screen.findByRole('alert')).textContent).toBe('Allow at least one file type.')
    expect(document.querySelector('dialog')).not.toBeNull()
  })

  test('reports a failed load and retries', async () => {
    let failing = true
    installFetch(['GET', /\/admin\/settings\/uploads$/, () => failing ? problem(500, 'Storage is unavailable.') : settings()])
    const user = userEvent.setup()
    render(<UploadSettings refreshSession={async () => {}} />)
    expect((await screen.findByRole('alert')).textContent).toContain('Storage is unavailable.')
    failing = false
    await user.click(screen.getByRole('button', { name: 'Retry' }))
    await waitFor(() => expect(screen.getByText('256 MiB (default)')).toBeTruthy())
  })
})
