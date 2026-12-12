import { describe, expect, test } from 'bun:test'
import { ensureThumbnail, type ThumbnailTools } from '../../../src/features/thumbnails/autoThumbnail'
import { cameraPosition } from '../../../src/features/viewer/renderThumbnail'
import { installFetch, json, problem } from '../../support/fakeApi'

const mesh = { positions: new Float32Array(9), dimensions: [1, 1, 1], radius: 1, triangles: 1, unit: null } as never
const files = [
  { id: 'f1', path: 'readme.txt', sizeBytes: 5 },
  { id: 'f2', path: 'docs/part.stl', sizeBytes: 100 },
  { id: 'f3', path: 'other.stl', sizeBytes: 100 },
]
const tools = (loaded: string[] = []): ThumbnailTools => ({
  load: async (request) => { loaded.push(request.url); return mesh },
  render: async () => new Blob(['png'], { type: 'image/png' }),
})
const routes = (thumbnailUpdatedAt: number | null, created = true) => [
  ['GET', /\/models\/m1$/, () => json({ thumbnailUpdatedAt })],
  ['GET', /\/files$/, () => json(files)],
  ['PUT', /\/thumbnail/, () => json({ updatedAt: 42, created })],
] as const

describe('ensureThumbnail', () => {
  test('draws a thumbnail from the first previewable file and saves it only if missing', async () => {
    const calls = installFetch(...routes(null))
    const loaded: string[] = []
    expect(await ensureThumbnail('m1', 'd1', { tools: tools(loaded) })).toEqual({ result: 'created', updatedAt: 42 })
    expect(loaded).toHaveLength(1)
    expect(loaded[0]).toMatch(/\/files\/f2$/)
    expect(calls.find((call) => call.method === 'PUT')!.query.get('onlyIfMissing')).toBe('true')
  })

  test('uses the freshly loaded draft without requesting it a second time', async () => {
    const calls = installFetch(...routes(null))
    const loaded: string[] = []
    expect(await ensureThumbnail('m1', 'd1', { files, tools: tools(loaded) })).toEqual({ result: 'created', updatedAt: 42 })
    expect(loaded).toEqual(['/api/v1/models/m1/drafts/d1/files/f2'])
    expect(calls.some((call) => call.path.endsWith('/files'))).toBe(false)
  })

  test('does nothing when the model already has a thumbnail', async () => {
    const calls = installFetch(...routes(7))
    expect(await ensureThumbnail('m1', 'd1', { tools: tools() })).toEqual({ result: 'exists' })
    expect(calls.some((call) => call.method === 'PUT')).toBe(false)
  })

  test('reports exists when the server kept a thumbnail chosen in the meantime', async () => {
    installFetch(...routes(null, false))
    expect(await ensureThumbnail('m1', 'd1', { tools: tools() })).toEqual({ result: 'exists' })
  })

  test('has nothing to draw without a previewable file, and never throws on failures', async () => {
    installFetch(['GET', /\/models\/m1$/, () => json({ thumbnailUpdatedAt: null })], ['GET', /\/files$/, () => json([files[0]])])
    expect(await ensureThumbnail('m1', 'd1', { tools: tools() })).toEqual({ result: 'no-file' })
    installFetch(['GET', /\/models\/m1$/, () => problem(500, 'down')])
    expect(await ensureThumbnail('m1', 'd1', { tools: tools() })).toEqual({ result: 'failed' })
    installFetch(...routes(null))
    const broken: ThumbnailTools = { load: async () => { throw new Error('bad mesh') }, render: async () => new Blob() }
    expect(await ensureThumbnail('m1', 'd1', { tools: broken })).toEqual({ result: 'failed' })
  })
})

describe('cameraPosition', () => {
  test('looks from the viewer default angle at a distance that grows with the radius', () => {
    const near = cameraPosition(1)
    const far = cameraPosition(2)
    expect(near[0] > 0 && near[1] < 0 && near[2] > 0).toBe(true)
    expect(far[0] / near[0]).toBeCloseTo(2)
  })
})
