import type { MeshData } from './meshPreview'

// Parsing a STEP file takes seconds, so the last few meshes stay in memory (about 9 MB each at most) for the next time they are opened.
const LIMIT = 5
const meshes = new Map<string, MeshData>()

export const cachedMesh = (key: string) => {
  const mesh = meshes.get(key)
  if (mesh) {
    meshes.delete(key)
    meshes.set(key, mesh)
  }
  return mesh
}

export function cacheMesh(key: string, mesh: MeshData) {
  meshes.set(key, mesh)
  if (meshes.size > LIMIT) meshes.delete(meshes.keys().next().value!)
}

export function clearMeshCache() {
  meshes.clear()
}
