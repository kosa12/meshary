import { api, csrfHeader, requireSuccess } from '../../api/client'
import { loadMesh } from '../viewer/loadMesh'
import { MAX_PREVIEW_BYTES, meshFormat, type MeshData, type MeshRequest } from '../viewer/meshPreview'

export type AutoThumbnail =
  | { result: 'created'; updatedAt: number }
  | { result: 'exists' | 'no-file' | 'failed' }

export type ThumbnailTools = {
  load: (request: MeshRequest, signal?: AbortSignal) => Promise<MeshData>
  render: (mesh: MeshData) => Promise<Blob>
}

const defaultTools: ThumbnailTools = {
  load: loadMesh,
  render: async (mesh) => (await import('../viewer/renderThumbnail')).renderThumbnail(mesh),
}

type StoredFile = { id: string; path: string; sizeBytes: number }

async function saveIfMissing(modelId: string, image: Blob) {
  const headers = await csrfHeader()
  const response = await fetch(`${api}/models/${modelId}/thumbnail?onlyIfMissing=true`, {
    method: 'PUT', headers: { ...headers, 'Content-Type': 'image/png' }, body: image,
  })
  await requireSuccess(response)
  return await response.json() as { updatedAt: number; created: boolean }
}

/**
 * Gives a model without a thumbnail one drawn from its first previewable file. Best effort and never throwing:
 * a thumbnail the user already chose is never replaced (the server decides), and any failure just leaves the card as it was.
 */
export async function ensureThumbnail(modelId: string, draftId: string, { signal, files, tools = defaultTools }: {
  signal?: AbortSignal
  files?: StoredFile[]
  tools?: ThumbnailTools
} = {}): Promise<AutoThumbnail> {
  try {
    const model = await fetch(`${api}/models/${modelId}`, { signal })
    await requireSuccess(model)
    if ((await model.json() as { thumbnailUpdatedAt: number | null }).thumbnailUpdatedAt !== null) return { result: 'exists' }

    if (!files) {
      const listing = await fetch(`${api}/models/${modelId}/drafts/${draftId}/files`, { signal })
      await requireSuccess(listing)
      files = await listing.json() as StoredFile[]
    }
    const first = files.find((file) => meshFormat(file.path) !== undefined && file.sizeBytes >= 1 && file.sizeBytes <= MAX_PREVIEW_BYTES)
    if (!first) return { result: 'no-file' }

    const mesh = await tools.load({ url: `${api}/models/${modelId}/drafts/${draftId}/files/${first.id}`, sizeBytes: first.sizeBytes,
      format: meshFormat(first.path)! }, signal)
    const embedded = mesh.threeMf?.thumbnail
    if (embedded) {
      try {
        const saved = await saveIfMissing(modelId, new Blob([embedded], { type: 'image/png' }))
        return saved.created ? { result: 'created', updatedAt: saved.updatedAt } : { result: 'exists' }
      } catch {
        // The slicer's picture may be too large or not a PNG the server accepts; draw one instead.
      }
    }
    const saved = await saveIfMissing(modelId, await tools.render(mesh))
    return saved.created ? { result: 'created', updatedAt: saved.updatedAt } : { result: 'exists' }
  } catch {
    return { result: 'failed' }
  }
}
