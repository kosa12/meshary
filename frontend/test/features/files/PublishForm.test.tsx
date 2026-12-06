import { describe, expect, test } from 'bun:test'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { PublishForm } from '../../../src/features/files/PublishForm'
import { installFetch, json, problem } from '../../support/fakeApi'

const setup = (overrides: Partial<Parameters<typeof PublishForm>[0]> = {}) => {
  const state = { published: 0, refreshed: 0 }
  render(<PublishForm modelId="m1" draftId="d1" disabled={false} hasFiles published={() => { state.published++ }}
    refreshSession={async () => { state.refreshed++ }} {...overrides} />)
  return state
}
const publishButton = () => screen.getByRole('button', { name: 'Publish revision' }) as HTMLButtonElement

describe('PublishForm', () => {
  test('asks for confirmation, then publishes with the changelog', async () => {
    const calls = installFetch(['POST', /\/drafts\/d1\/publish$/, () => json({ sequence: 1 }, 201)])
    const state = setup()
    const user = userEvent.setup()
    await user.type(screen.getByLabelText('Changelog (optional)'), 'First release')
    await user.click(publishButton())
    expect(await screen.findByRole('alertdialog')).toBeTruthy()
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
    await user.click(await screen.findByRole('button', { name: 'Cancel' }))
    expect(state.published).toBe(0)
    expect(calls.filter((call) => call.method === 'POST')).toHaveLength(0)
  })

  test('cannot publish an empty draft or while busy', () => {
    setup({ hasFiles: false })
    expect(publishButton().disabled).toBe(true)
    expect(screen.getByText('Add at least one file to publish.')).toBeTruthy()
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
    expect(publishButton().disabled).toBe(false)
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
