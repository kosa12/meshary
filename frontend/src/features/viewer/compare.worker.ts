import { compareMeshes } from './meshChanges'
import type { MeshData } from './meshPreview'

self.onmessage = ({ data }: MessageEvent<[MeshData, MeshData]>) => {
  try {
    const result = compareMeshes(data[0], data[1])
    self.postMessage(result, { transfer: [result.same.buffer, result.added.buffer, result.removed.buffer] })
  } catch (failure) {
    self.postMessage({ error: failure instanceof Error ? failure.message : 'Could not compare these meshes.' })
  }
}
