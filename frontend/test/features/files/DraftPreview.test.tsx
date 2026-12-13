import { describe, expect, mock, test } from 'bun:test'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { PreviewBoundary } from '../../../src/features/viewer/PreviewBoundary'
import { installFetch, json, problem } from '../../support/fakeApi'

// The real viewer needs WebGL, which no test DOM provides; the stand-in drives the same callbacks.
mock.module('../../../src/features/viewer/MeshViewer', () => ({
  default: ({ url, format, onExtracted, onThumbnail }: {
    url: string; format: string; onExtracted: (report: unknown) => void; onThumbnail: (image: Blob) => void
  }) => (
    <div data-testid="viewer">
      <span>{format} {url}</span>
      <button onClick={() => onExtracted({ status: 'SUCCEEDED', parserVersion: 1, dimensions: [1, 2, 3], unit: 'mm', triangles: 12, objects: null })}>report</button>
      <button onClick={() => onThumbnail(new Blob([new Uint8Array(7)], { type: 'image/png' }))}>capture</button>
    </div>
  ),
}))
const { DraftFiles } = await import('../../../src/features/files')

const file = { id: 'f1', path: 'gear.stl', sizeBytes: 100, kind: 'MESH', createdAt: 1, format: 'stl', sha256: 'cd'.repeat(32), metadata: null }
const props = { discarded: () => {}, title: 'Gear', revision: null, modelId: 'm1', draftId: 'd1', close: () => {}, refreshSession: async () => {}, thumbnailSaved: () => {}, published: () => {} }

describe('DraftFiles preview', () => {
  test('opens the viewer for a mesh, stores reported details and captured thumbnails, then closes it', async () => {
    const saved = { status: 'SUCCEEDED', dimensions: [1, 2, 3], unit: 'mm', triangles: 12, objects: null, error: null, updatedAt: 2 }
    const versions: number[] = []
    const calls = installFetch(
      ['GET', /\/drafts\/d1\/files$/, () => [file]],
      ['PUT', /\/files\/f1\/metadata$/, () => json(saved)],
      ['PUT', /\/thumbnail$/, () => json({ updatedAt: 9 })])
    const user = userEvent.setup()
    render(<DraftFiles {...props} thumbnailSaved={(version) => versions.push(version)} />)
    await user.click(await screen.findByRole('button', { name: 'Preview gear.stl' }))
    expect((await screen.findByTestId('viewer')).textContent).toContain('stl /api/v1/models/m1/drafts/d1/files/f1')

    await user.click(screen.getByRole('button', { name: 'report' }))
    await user.click(screen.getByText('File details', { selector: 'summary' }))
    expect(await screen.findByText(/1 × 2 × 3 mm, 12 triangles/)).toBeTruthy()
    const metadata = calls.find((call) => call.path.endsWith('/metadata'))!
    expect(metadata.headers['content-type']).toBe('application/json')
    expect(JSON.parse(metadata.body!)).toMatchObject({ status: 'SUCCEEDED', triangles: 12 })

    await user.click(screen.getByRole('button', { name: 'capture' }))
    await waitFor(() => expect(versions).toEqual([9]))
    expect(screen.getByText('Thumbnail saved.')).toBeTruthy()

    await user.click(screen.getByRole('button', { name: 'Close preview' }))
    expect(screen.queryByTestId('viewer')).toBeNull()
  })

  test('shows a message when reporting details fails', async () => {
    installFetch(['GET', /\/drafts\/d1\/files$/, () => [file]], ['PUT', /\/metadata$/, () => problem(400, 'Details were not accepted.')])
    const user = userEvent.setup()
    render(<DraftFiles {...props} />)
    await user.click(await screen.findByRole('button', { name: 'Preview gear.stl' }))
    await user.click(await screen.findByRole('button', { name: 'report' }))
    expect((await screen.findByRole('alert')).textContent).toBe('Details were not accepted.')
  })

  test('the extraction button opens the same viewer', async () => {
    installFetch(['GET', /\/drafts\/d1\/files$/, () => [file]])
    const user = userEvent.setup()
    render(<DraftFiles {...props} />)
    await screen.findByRole('link', { name: 'gear.stl' })
    await user.click(screen.getByText('File details', { selector: 'summary' }))
    await user.click(screen.getByRole('button', { name: 'Run extraction for gear.stl' }))
    expect(await screen.findByTestId('viewer')).toBeTruthy()
  })
})

describe('PreviewBoundary', () => {
  test('renders children, and a download hint instead of a crashed viewer', () => {
    const explode = () => { throw new Error('webgl') }
    const Broken = () => explode() as never
    const quiet = console.error
    console.error = () => {}
    try {
      const { rerender } = render(<PreviewBoundary><p>fine</p></PreviewBoundary>)
      expect(screen.getByText('fine')).toBeTruthy()
      rerender(<PreviewBoundary key="x"><Broken /></PreviewBoundary>)
      expect(screen.getByRole('alert').textContent).toContain('could not start')
    } finally {
      console.error = quiet
    }
  })

  test('autoPreview opens the first previewable file once the list loads, skipping other files', async () => {
    installFetch(['GET', /\/drafts\/d1\/files$/, () => [{ ...file, id: 'f0', path: 'notes.pdf', kind: 'DOCUMENT', format: 'pdf' }, file]])
    render(<DraftFiles {...props} autoPreview />)
    expect((await screen.findByTestId('viewer')).textContent).toContain('/files/f1')
  })

  test('autoPreview with no previewable file just lists the files', async () => {
    installFetch(['GET', /\/drafts\/d1\/files$/, () => [{ ...file, id: 'f0', path: 'notes.pdf', kind: 'DOCUMENT', format: 'pdf' }]])
    render(<DraftFiles {...props} autoPreview />)
    expect(await screen.findByRole('list', { name: 'Stored files' })).toBeTruthy()
    expect(screen.queryByTestId('viewer')).toBeNull()
  })
})
