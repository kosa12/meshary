import { describe, expect, test } from 'bun:test'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ModelLibrary } from '../../../src/features/library'
import { empty, installFetch, json, model, page, problem } from '../../support/fakeApi'

const noRefresh = async () => {}
const models = [model({ id: 'm1', title: 'Gear' }), model({ id: 'm2', title: 'Hinge' }), model({ id: 'm3', title: 'Lid' })]
const labels = [
  ['GET', /\/collections$/, () => [{ id: 'c1', name: 'Shelf', modelCount: 0 }]],
  ['GET', /\/tags$/, () => [{ id: 't1', name: 'printed', modelCount: 0 }]],
] as Parameters<typeof installFetch>

const ok = (...ids: string[]) => json({ succeeded: ids.length, failed: 0, results: ids.map((id) => ({ id, ok: true, code: null })) })
const bar = () => within(screen.getByRole('form', { name: 'Bulk actions' }))
const bulkCalls = (calls: ReturnType<typeof installFetch>) => calls.filter((call) => call.path === '/api/v1/models/bulk')

describe('bulk actions', () => {
  test('shows the bar with a selection count, select all and clear', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page(models)])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    const bar = await screen.findByRole('form', { name: 'Bulk actions' })
    expect(within(bar).getByText('0 of 3 models selected')).toBeTruthy()
    expect(within(bar).queryByRole('button', { name: /Apply/ })).toBeNull()
    await user.click(screen.getByRole('checkbox', { name: 'Select Gear' }))
    expect(within(bar).getByText('1 of 3 models selected')).toBeTruthy()
    await user.click(within(bar).getByRole('button', { name: 'Select all on this page' }))
    expect(within(bar).getByText('3 of 3 models selected')).toBeTruthy()
    expect((within(bar).getByRole('button', { name: 'Select all on this page' }) as HTMLButtonElement).disabled).toBe(true)
    await user.click(screen.getByRole('checkbox', { name: 'Select Lid' }))
    expect(within(bar).getByText('2 of 3 models selected')).toBeTruthy()
    await user.click(within(bar).getByRole('button', { name: 'Clear selection' }))
    expect(within(bar).getByText('0 of 3 models selected')).toBeTruthy()
  })

  test('is not shown for an empty library', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page([])])
    render(<ModelLibrary refreshSession={noRefresh} />)
    await screen.findByText('Your library is empty.')
    expect(screen.queryByRole('form', { name: 'Bulk actions' })).toBeNull()
  })

  test('adds a collection to the selected models only after a collection is chosen', async () => {
    const calls = installFetch(...labels, ['GET', /\/models$/, () => page(models)], ['POST', /\/models\/bulk$/, () => ok('m1', 'm3')])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('checkbox', { name: 'Select Gear' }))
    await user.click(screen.getByRole('checkbox', { name: 'Select Lid' }))
    const apply = screen.getByRole('button', { name: 'Apply to 2 models' }) as HTMLButtonElement
    expect(apply.disabled).toBe(true)
    await waitFor(() => expect(bar().getByLabelText('Collection').querySelectorAll('option').length).toBe(2))
    await user.selectOptions(bar().getByLabelText('Collection'), 'c1')
    expect(apply.disabled).toBe(false)
    await user.click(apply)
    expect(await screen.findByText('2 models updated.')).toBeTruthy()
    const body = new URLSearchParams(bulkCalls(calls)[0].body!)
    expect(body.get('action')).toBe('ADD_COLLECTION')
    expect(body.getAll('ids')).toEqual(['m1', 'm3'])
    expect(body.get('label')).toBe('c1')
    expect(bulkCalls(calls)[0].headers['x-csrf-token']).toBe('token')
  })

  test('uses tags for tag actions and offers no label for favorites', async () => {
    const calls = installFetch(...labels, ['GET', /\/models$/, () => page(models)], ['POST', /\/models\/bulk$/, () => ok('m2')])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('checkbox', { name: 'Select Hinge' }))
    await user.selectOptions(screen.getByLabelText('Action'), 'REMOVE_TAG')
    await waitFor(() => expect(bar().getByLabelText('Tag').querySelectorAll('option').length).toBe(2))
    await user.selectOptions(bar().getByLabelText('Tag'), 't1')
    await user.click(screen.getByRole('button', { name: 'Apply to 1 model' }))
    expect(await screen.findByText('1 model updated.')).toBeTruthy()
    expect(new URLSearchParams(bulkCalls(calls)[0].body!).get('action')).toBe('REMOVE_TAG')

    await user.click(screen.getByRole('checkbox', { name: 'Select Hinge' }))
    await user.selectOptions(screen.getByLabelText('Action'), 'FAVORITE')
    expect(bar().queryByLabelText('Tag')).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Apply to 1 model' }))
    await waitFor(() => expect(bulkCalls(calls).length).toBe(2))
    const second = new URLSearchParams(bulkCalls(calls)[1].body!)
    expect(second.get('action')).toBe('FAVORITE')
    expect(second.has('label')).toBe(false)
  })

  test('deletes only after confirmation', async () => {
    const calls = installFetch(...labels, ['GET', /\/models$/, () => page(models)], ['POST', /\/models\/bulk$/, () => ok('m1')])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('checkbox', { name: 'Select Gear' }))
    await user.selectOptions(screen.getByLabelText('Action'), 'DELETE')
    await user.click(screen.getByRole('button', { name: 'Apply to 1 model' }))
    let dialog = await screen.findByRole('alertdialog')
    expect(within(dialog).getByRole('heading', { name: 'Delete 1 model?' })).toBeTruthy()
    await user.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
    expect(bulkCalls(calls)).toHaveLength(0)
    expect(screen.getByText('1 of 3 models selected')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Apply to 1 model' }))
    dialog = await screen.findByRole('alertdialog')
    await user.click(within(dialog).getByRole('button', { name: 'Delete 1 model' }))
    expect(await screen.findByText('1 model updated.')).toBeTruthy()
  })

  test('names the number of models in the delete confirmation', async () => {
    const calls = installFetch(...labels, ['GET', /\/models$/, () => page(models)], ['POST', /\/models\/bulk$/, () => ok('m1', 'm2', 'm3')])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('button', { name: 'Select all on this page' }))
    await user.selectOptions(screen.getByLabelText('Action'), 'DELETE')
    await user.click(screen.getByRole('button', { name: 'Apply to 3 models' }))
    const dialog = await screen.findByRole('alertdialog')
    expect(within(dialog).getByRole('heading', { name: 'Delete 3 models?' })).toBeTruthy()
    expect(within(dialog).getByText('These 3 models and their drafts will be permanently deleted. This cannot be undone.')).toBeTruthy()
    await user.click(within(dialog).getByRole('button', { name: 'Delete 3 models' }))
    expect(await screen.findByText('3 models updated.')).toBeTruthy()
    expect(new URLSearchParams(bulkCalls(calls)[0].body!).getAll('ids')).toEqual(['m1', 'm2', 'm3'])
  })

  test('reports partial failure and keeps the failed models selected', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page(models)], ['POST', /\/models\/bulk$/, () => json({
      succeeded: 1, failed: 1, results: [{ id: 'm1', ok: true, code: null }, { id: 'm2', ok: false, code: 'model_not_found' }] })])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('checkbox', { name: 'Select Gear' }))
    await user.click(screen.getByRole('checkbox', { name: 'Select Hinge' }))
    await user.selectOptions(screen.getByLabelText('Action'), 'FAVORITE')
    await user.click(screen.getByRole('button', { name: 'Apply to 2 models' }))
    expect((await screen.findByRole('alert')).textContent).toBe('1 model updated. 1 could not be changed and remain selected.')
    await waitFor(() => expect(screen.getByText('1 of 3 models selected')).toBeTruthy())
    expect((screen.getByRole('checkbox', { name: 'Select Hinge' }) as HTMLInputElement).checked).toBe(true)
    expect((screen.getByRole('checkbox', { name: 'Select Gear' }) as HTMLInputElement).checked).toBe(false)
  })

  test('shows the server message when the request is refused', async () => {
    installFetch(...labels, ['GET', /\/models$/, () => page(models)], ['POST', /\/models\/bulk$/, () => problem(404, 'That collection or tag does not exist.')])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('checkbox', { name: 'Select Gear' }))
    await user.selectOptions(screen.getByLabelText('Action'), 'UNFAVORITE')
    await user.click(screen.getByRole('button', { name: 'Apply to 1 model' }))
    expect((await screen.findByRole('alert')).textContent).toBe('That collection or tag does not exist.')
    expect(screen.getByText('1 of 3 models selected')).toBeTruthy()
  })

  test('drops selected models that are no longer on the page', async () => {
    installFetch(...labels, ['GET', /\/models$/, (call) =>
      call.query.get('page') === '1' ? page([model({ id: 'm9', title: 'Other' })]) : page(models, true)])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={noRefresh} />)
    await user.click(await screen.findByRole('checkbox', { name: 'Select Gear' }))
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('heading', { name: 'Other' })).toBeTruthy()
    expect(screen.getByText('0 of 1 model selected')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Previous' }))
    await screen.findByRole('heading', { name: 'Gear' })
    expect(screen.getByText('0 of 3 models selected')).toBeTruthy()
  })

  test('hands an expired session back to the app', async () => {
    let refreshed = 0
    installFetch(...labels, ['GET', /\/models$/, () => page(models)], ['POST', /\/models\/bulk$/, () => empty(401)])
    const user = userEvent.setup()
    render(<ModelLibrary refreshSession={async () => { refreshed++ }} />)
    await user.click(await screen.findByRole('checkbox', { name: 'Select Gear' }))
    await user.selectOptions(screen.getByLabelText('Action'), 'FAVORITE')
    await user.click(screen.getByRole('button', { name: 'Apply to 1 model' }))
    await waitFor(() => expect(refreshed).toBe(1))
  })
})
