import { describe, expect, test } from 'bun:test'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { LabelChips, LabelManager, ModelLabels } from '../../../src/features/labels'
import { empty, installFetch, json, problem } from '../../support/fakeApi'

const noRefresh = async () => {}

describe('LabelChips', () => {
  test('renders nothing without labels and groups collections and tags otherwise', () => {
    const { container, rerender } = render(<LabelChips collections={[]} tags={[]} />)
    expect(container.innerHTML).toBe('')
    rerender(<LabelChips collections={[{ id: 'c', name: 'Shelf' }]} tags={[{ id: 't', name: 'printed' }]} />)
    expect(within(screen.getByRole('list', { name: 'Collections' })).getByText('Shelf')).toBeTruthy()
    expect(within(screen.getByRole('list', { name: 'Tags' })).getByText('#printed')).toBeTruthy()
    rerender(<LabelChips collections={[{ id: 'c', name: 'Shelf' }]} tags={[]} />)
    expect(screen.queryByRole('list', { name: 'Tags' })).toBeNull()
  })
})

describe('LabelManager', () => {
  function stubLabels() {
    const state = {
      collections: [{ id: 'c1', name: 'Robots', modelCount: 2 }],
      tags: [{ id: 't1', name: 'printed', modelCount: 1 }, { id: 't2', name: 'draft', modelCount: 0 }],
    }
    const calls = installFetch(
      ['GET', /\/collections$/, () => state.collections],
      ['GET', /\/tags$/, () => state.tags],
      ['POST', /\/collections$/, (call) => {
        state.collections.push({ id: 'c2', name: new URLSearchParams(call.body!).get('name')!, modelCount: 0 })
        return json({}, 201)
      }],
      ['PUT', /\/collections\/c1$/, (call) => {
        state.collections[0].name = new URLSearchParams(call.body!).get('name')!
        return json({})
      }],
      ['DELETE', /\/tags\/t1$/, () => { state.tags.shift(); return empty() }],
    )
    return { state, calls }
  }

  test('lists collections and tags with model counts and empty states', async () => {
    installFetch(['GET', /\/collections$/, () => []], ['GET', /\/tags$/, () => [{ id: 't1', name: 'printed', modelCount: 1 }]])
    render(<LabelManager refreshSession={noRefresh} changed={() => {}} />)
    expect(await screen.findByText('No collections yet.')).toBeTruthy()
    expect(await screen.findByText('1 model')).toBeTruthy()
  })

  test('creates a collection and tells the library it changed', async () => {
    const { calls } = stubLabels()
    let changed = 0
    const user = userEvent.setup()
    render(<LabelManager refreshSession={noRefresh} changed={() => { changed++ }} />)
    await screen.findByText('Robots')
    await user.type(screen.getByLabelText('New collection'), 'Parts')
    await user.click(screen.getByRole('button', { name: 'Add collection' }))
    expect(await screen.findByText('Parts')).toBeTruthy()
    expect(changed).toBe(1)
    expect(calls.find((call) => call.method === 'POST')!.body).toBe('name=Parts')
    expect((screen.getByLabelText('New collection') as HTMLInputElement).value).toBe('')
  })

  test('renames a collection and can cancel a rename', async () => {
    stubLabels()
    const user = userEvent.setup()
    render(<LabelManager refreshSession={noRefresh} changed={() => {}} />)
    await user.click(await screen.findByRole('button', { name: 'Rename Robots' }))
    await user.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.getByRole('button', { name: 'Rename Robots' })).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Rename Robots' }))
    const field = screen.getByLabelText('New name')
    await user.clear(field)
    await user.type(field, 'Bots')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Bots')).toBeTruthy()
  })

  test('deletes a tag only after confirmation', async () => {
    const { calls } = stubLabels()
    const user = userEvent.setup()
    render(<LabelManager refreshSession={noRefresh} changed={() => {}} />)
    await screen.findByText('printed')
    await user.click(screen.getByRole('button', { name: 'Delete printed' }))
    const dialog = await screen.findByRole('alertdialog')
    expect(within(dialog).getByRole('heading', { name: 'Delete the tag “printed”?' })).toBeTruthy()
    expect(within(dialog).getByText(/Models that use it are kept/)).toBeTruthy()
    await user.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    expect(calls.some((call) => call.method === 'DELETE')).toBe(false)
    await user.click(screen.getByRole('button', { name: 'Delete printed' }))
    await user.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Delete tag' }))
    await waitFor(() => expect(screen.queryByText('printed')).toBeNull())
  })

  test('shows the server message when a duplicate name is refused', async () => {
    installFetch(
      ['GET', /\/(collections|tags)$/, () => []],
      ['POST', /\/collections$/, () => problem(409, 'You already have a collection with that name.')],
    )
    const user = userEvent.setup()
    render(<LabelManager refreshSession={noRefresh} changed={() => {}} />)
    await screen.findByText('No collections yet.')
    await user.type(screen.getByLabelText('New collection'), 'Robots')
    await user.click(screen.getByRole('button', { name: 'Add collection' }))
    expect((await screen.findByRole('alert')).textContent).toBe('You already have a collection with that name.')
  })

  test('reports a failed load and hands an expired session back to the app', async () => {
    let refreshed = 0
    installFetch(['GET', /\/collections$/, () => problem(500, 'Could not list collections.')], ['GET', /\/tags$/, () => []],
      ['POST', /\/tags$/, () => problem(401, 'Sign in')])
    const user = userEvent.setup()
    render(<LabelManager refreshSession={async () => { refreshed++ }} changed={() => {}} />)
    expect((await screen.findByRole('alert')).textContent).toBe('Could not list collections.')
    await user.type(await screen.findByLabelText('New tag'), 'x')
    await user.click(screen.getByRole('button', { name: 'Add tag' }))
    await waitFor(() => expect(refreshed).toBe(1))
  })
})

describe('ModelLabels', () => {
  const lists = [
    ['GET', /\/collections$/, () => [{ id: 'c1', name: 'Robots', modelCount: 1 }, { id: 'c2', name: 'Parts', modelCount: 0 }]],
    ['GET', /\/tags$/, () => []],
  ] as Parameters<typeof installFetch>

  test('shows current memberships and toggles them with PUT and DELETE', async () => {
    const calls = installFetch(...lists,
      ['PUT', /\/models\/m1\/collections\/c2$/, () => empty()],
      ['DELETE', /\/models\/m1\/collections\/c1$/, () => empty()])
    let changed = 0
    const user = userEvent.setup()
    render(<ModelLabels modelId="m1" title="Gear" collections={[{ id: 'c1', name: 'Robots' }]} tags={[]}
      refreshSession={noRefresh} changed={async () => { changed++ }} close={() => {}} />)
    const robots = await screen.findByRole('checkbox', { name: 'Robots' }) as HTMLInputElement
    expect(robots.checked).toBe(true)
    expect((screen.getByRole('checkbox', { name: 'Parts' }) as HTMLInputElement).checked).toBe(false)
    expect(await screen.findByText('None yet. Add one below.')).toBeTruthy()
    await user.click(screen.getByRole('checkbox', { name: 'Parts' }))
    await user.click(robots)
    await waitFor(() => expect(changed).toBe(2))
    expect(calls.filter((call) => call.method !== 'GET').map((call) => `${call.method} ${call.path}`)).toEqual([
      'PUT /api/v1/models/m1/collections/c2', 'DELETE /api/v1/models/m1/collections/c1'])
  })

  test('creates a new tag and assigns it to the model', async () => {
    const calls = installFetch(...lists,
      ['POST', /\/tags$/, () => json({ id: 't9', name: 'new' }, 201)],
      ['PUT', /\/models\/m1\/tags\/t9$/, () => empty()])
    let changed = 0
    const user = userEvent.setup()
    render(<ModelLabels modelId="m1" title="Gear" collections={[]} tags={[]} refreshSession={noRefresh}
      changed={async () => { changed++ }} close={() => {}} />)
    await user.type(await screen.findByLabelText('New tag'), 'new')
    await user.click(screen.getAllByRole('button', { name: 'Add and assign' })[1])
    await waitFor(() => expect(changed).toBe(1))
    expect(calls.map((call) => `${call.method} ${call.path}`)).toContain('PUT /api/v1/models/m1/tags/t9')
  })

  test('shows an error when assigning fails and closes on Done', async () => {
    installFetch(...lists, ['PUT', /\/models\/m1\/collections\/c2$/, () => problem(404, 'That collection no longer exists.')])
    let closed = 0
    const user = userEvent.setup()
    render(<ModelLabels modelId="m1" title="Gear" collections={[]} tags={[]} refreshSession={noRefresh}
      changed={async () => {}} close={() => { closed++ }} />)
    await user.click(await screen.findByRole('checkbox', { name: 'Parts' }))
    expect((await screen.findByRole('alert')).textContent).toBe('That collection no longer exists.')
    await user.click(screen.getByRole('button', { name: 'Done' }))
    expect(closed).toBe(1)
  })
})
