import { expect, test } from 'bun:test'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Compare } from '../../../src/features/revisions/Compare'
import { PublishForm } from '../../../src/features/files/PublishForm'
import { installFetch, problem } from '../../support/fakeApi'

const revisions = [2, 1].map(sequence => ({ sequence, id: 'r' + sequence, current: sequence === 2,
  changelog: null, publishedAt: sequence, fileCount: 1 }))
const props = { modelId: 'm', close: () => {}, refreshSession: async () => {} }
const file = { id: 'old', path: 'shape.obj', sizeBytes: 120, sha256: 'abc', kind: 'MESH' as const,
  format: 'obj', createdAt: 1, metadata: null }

test('restore confirms the replacement, keeps errors visible and retries with the selected source', async () => {
  let restored = false, tries = 0
  const calls = installFetch(['GET', /\/revisions$/, () => revisions], ['GET', /r1\/files$/, () => [file]],
    ['POST', /\/restore$/, () => tries++ ? {} : problem(409, 'Draft changed')])
  render(<Compare {...props} draft={{ id: 'd', baseId: 'r1', files: [{ ...file, id: 'new', sha256: 'def' }],
    restored: () => { restored = true } }} />)
  const user = userEvent.setup()
  expect(await screen.findByText('View 3D')).toBeTruthy()
  await user.click(screen.getByText('Restore'))
  expect(tries).toBe(0)
  await user.click(screen.getByText('Restore file'))
  expect((await screen.findByRole('alert')).textContent).toContain('Draft changed')
  expect(restored).toBe(false)
  await user.click(screen.getByText('Restore file'))
  await waitFor(() => expect(restored).toBe(true))
  expect(Object.fromEntries(new URLSearchParams(calls.at(-1)!.body!))).toEqual({
    revision: 'r1', source: 'old', replaces: 'new',
  })
})

test('review warns when cloned files have new IDs but identical contents', async () => {
  installFetch(['GET', /r1\/files$/, () => [file]])
  render(<PublishForm {...props} baseId="r1" draftId="d" title="Shape" disabled={false}
    files={[{ ...file, id: 'new' }]} incomplete={0} published={() => {}} />)
  await userEvent.setup().click(screen.getByText('Review & publish'))
  expect(await screen.findByText(/No file changes/)).toBeTruthy()
  expect(screen.getByText('1 unchanged').closest('details')?.open).toBe(false)
})
