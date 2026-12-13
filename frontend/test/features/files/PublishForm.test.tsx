import { describe, expect, test } from 'bun:test'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { PublishForm } from '../../../src/features/files/PublishForm'
import { installFetch, json, problem } from '../../support/fakeApi'

const setup = (overrides: Partial<Parameters<typeof PublishForm>[0]> = {}) => {
  const state = { published: 0, refreshed: 0 }
  render(<PublishForm modelId="m1" draftId="d1" title="Gear" disabled={false} incomplete={0}
    files={[{ id: 'f1', path: 'gear.stl', sizeBytes: 1024, kind: 'MESH', createdAt: 1, format: 'stl', sha256: 'abc', metadata: null }]}
    published={(sequence) => { state.published = sequence }}
    refreshSession={async () => { state.refreshed++ }} {...overrides} />)
  return state
}
const publishButton = () => screen.getByRole('button', { name: 'Review & publish' }) as HTMLButtonElement

describe('PublishForm', () => {
  test('asks for confirmation, then publishes with the changelog', async () => {
    const calls = installFetch(['POST', /\/drafts\/d1\/publish$/, () => json({ sequence: 1 }, 201)])
    const state = setup()
    const user = userEvent.setup()
    await user.click(publishButton())
    expect(await screen.findByRole('dialog', { name: 'Publish revision' })).toBeTruthy()
    expect(screen.getByText('gear.stl')).toBeTruthy()
    expect(screen.getByText('1 file · 1 KiB')).toBeTruthy()
    await user.type(screen.getByLabelText('Changelog (optional)'), 'First release')
    expect(calls.filter((call) => call.method === 'POST')).toHaveLength(0)
    await user.click(screen.getByRole('button', { name: 'Publish' }))
    await waitFor(() => expect(state.published).toBe(1))
    expect(new URLSearchParams(calls.find((call) => call.method === 'POST')!.body!).get('changelog')).toBe('First release')
  })

  test('does nothing when the confirmation is cancelled', async () => {
    const calls = installFetch(['POST', /publish$/, () => json({}, 201)])
    const state = setup()
    const user = userEvent.setup()
    await user.click(publishButton())
    await user.click(await screen.findByRole('button', { name: 'Back to draft' }))
    expect(state.published).toBe(0)
    expect(calls.filter((call) => call.method === 'POST')).toHaveLength(0)
  })

  test('warns about incomplete uploads and keeps the changelog when returning to the draft', async () => {
    setup({ incomplete: 1 })
    const user = userEvent.setup()
    await user.click(publishButton())
    expect((await screen.findByRole('alert')).textContent).toContain('1 upload did not finish')
    await user.type(screen.getByLabelText('Changelog (optional)'), 'Adjusted fit')
    await user.click(screen.getByRole('button', { name: 'Back to draft' }))
    await user.click(publishButton())
    expect((screen.getByLabelText('Changelog (optional)') as HTMLTextAreaElement).value).toBe('Adjusted fit')
  })

  test('cannot publish an empty draft or while busy', () => {
    setup({ files: [] })
    expect(publishButton().disabled).toBe(true)
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  test('is disabled while uploads are running', () => {
    setup({ disabled: true })
    expect(publishButton().disabled).toBe(true)
  })

  test('shows the server message when publishing fails and stays available', async () => {
    installFetch(['POST', /publish$/, () => problem(409, 'Add at least one file before publishing.')])
    const state = setup()
    const user = userEvent.setup()
    await user.click(publishButton())
    await user.click(await screen.findByRole('button', { name: 'Publish' }))
    expect((await screen.findByRole('alert')).textContent).toBe('Add at least one file before publishing.')
    expect(state.published).toBe(0)
    expect((screen.getByRole('button', { name: 'Publish' }) as HTMLButtonElement).disabled).toBe(false)
  })

  test('hands an expired session back to the app', async () => {
    installFetch(['POST', /publish$/, () => problem(401, 'Sign in')])
    const state = setup()
    const user = userEvent.setup()
    await user.click(publishButton())
    await user.click(await screen.findByRole('button', { name: 'Publish' }))
    await waitFor(() => expect(state.refreshed).toBe(1))
    expect(state.published).toBe(0)
  })
})
