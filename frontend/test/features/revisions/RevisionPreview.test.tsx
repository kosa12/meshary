import { describe, expect, mock, test } from 'bun:test'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { installFetch, json, problem } from '../../support/fakeApi'

// The real viewer needs WebGL; the stand-in shows what it was asked to load.
mock.module('../../../src/features/viewer/MeshViewer', () => ({
  default: ({ url, format, onThumbnail }: { url: string; format: string; onThumbnail: (image: Blob) => void }) => (
    <div data-testid="viewer"><span>{format} {url}</span><button onClick={() => onThumbnail(new Blob([new Uint8Array(7)]))}>capture</button></div>
  ),
}))
const { RevisionPreview } = await import('../../../src/features/revisions')

const file = (id: string, path: string) => ({ id, path, sizeBytes: 10, kind: 'MESH', createdAt: 1, format: 'stl', sha256: 'ab'.repeat(32), metadata: null })
const props = { modelId: 'm1', title: 'Gear', close: () => {}, refreshSession: async () => {}, thumbnailSaved: () => {} }
const revisions = [{ id: 'r1', sequence: 1, current: false }, { id: 'r2', sequence: 2, current: true }]

describe('RevisionPreview', () => {
  test('previews the first mesh of the current revision and saves a captured thumbnail', async () => {
    const versions: number[] = []
    const calls = installFetch(
      ['GET', /\/revisions$/, () => revisions],
      ['GET', /\/revisions\/r2\/files$/, () => [file('f0', 'notes.pdf'), file('f1', 'gear.stl')]],
      ['PUT', /\/thumbnail$/, () => json({ updatedAt: 9 })])
    render(<RevisionPreview {...props} thumbnailSaved={(version) => versions.push(version)} />)
    expect((await screen.findByTestId('viewer')).textContent).toContain('stl /api/v1/models/m1/revisions/r2/files/f1')
    await userEvent.setup().click(screen.getByRole('button', { name: 'capture' }))
    await screen.findByTestId('viewer')
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(versions).toEqual([9])
    expect(calls.some((call) => call.method === 'PUT' && call.path.endsWith('/models/m1/thumbnail'))).toBe(true)
  })

  test('lists every previewable file of the revision and switches between them', async () => {
    installFetch(
      ['GET', /\/revisions$/, () => revisions],
      ['GET', /\/revisions\/r2\/files$/, () => [file('f0', 'notes.pdf'), file('f1', 'gear.stl'), file('f2', 'lid.obj')]])
    render(<RevisionPreview {...props} />)
    const viewer = await screen.findByTestId('viewer')
    expect(viewer.textContent).toContain('/files/f1')
    const user = userEvent.setup()
    const lid = screen.getByRole('button', { name: 'lid.obj' })
    expect(screen.queryByRole('button', { name: 'notes.pdf' })).toBeNull()
    await user.click(lid)
    expect(screen.getByTestId('viewer').textContent).toContain('obj /api/v1/models/m1/revisions/r2/files/f2')
    expect(lid.getAttribute('aria-pressed')).toBe('true')
    // The same viewer element is kept, so the 3D canvas is not rebuilt; only what it shows changes.
    expect(screen.getByTestId('viewer')).toBe(viewer)
  })

  test('says so when the current revision has nothing to preview, or loading fails', async () => {
    installFetch(['GET', /\/revisions$/, () => revisions], ['GET', /\/revisions\/r2\/files$/, () => [file('f0', 'notes.pdf')]])
    const { unmount } = render(<RevisionPreview {...props} />)
    expect(await screen.findByText('The current revision has no file that can be previewed.')).toBeTruthy()
    unmount()
    installFetch(['GET', /\/revisions$/, () => problem(500, 'Storage is unavailable.')])
    render(<RevisionPreview {...props} />)
    expect((await screen.findByRole('alert')).textContent).toContain('Storage is unavailable.')
  })
})
