import type { MeshData } from './meshPreview'

type Summary = Pick<MeshData, 'dimensions' | 'unit' | 'triangles' | 'simplifiedTo'>
export type Comparison = {
  before: Summary
  after: Summary
  same: Float32Array<ArrayBuffer>
  added: Float32Array<ArrayBuffer>
  removed: Float32Array<ArrayBuffer>
}

const summary = ({ dimensions, unit, triangles, simplifiedTo }: MeshData) => ({ dimensions, unit, triangles, simplifiedTo })

// Sort quantized vertices within each face so winding, vertex order and export order don't matter.
function index(positions: Float32Array) {
  const keys = new Int32Array(positions.length)
  for (let i = 0; i < keys.length; i++) keys[i] = Math.round(positions[i] * 100000)
  function order(a: number, b: number) {
    if ((keys[a] - keys[b] || keys[a + 1] - keys[b + 1] || keys[a + 2] - keys[b + 2]) <= 0) return
    for (let i = 0; i < 3; i++) {
      const value = keys[a + i]
      keys[a + i] = keys[b + i]
      keys[b + i] = value
    }
  }
  const offsets = new Uint32Array(positions.length / 9)
  for (let i = 0; i < positions.length; i += 9) {
    order(i, i + 3)
    order(i + 3, i + 6)
    order(i, i + 3)
    offsets[i / 9] = i
  }
  offsets.sort((a, b) => compare(keys, a, keys, b))
  return { offsets, keys }
}

function compare(a: Int32Array, i: number, b: Int32Array, j: number) {
  for (let k = 0; k < 9; k++) {
    const delta = a[i + k] - b[j + k]
    if (delta) return delta
  }
  return 0
}

// Only the comparison worker owns these buffers. Reconstruct the file coordinates in one shared frame.
export function compareMeshes(before: MeshData, after: MeshData): Comparison {
  if (before.unit !== after.unit) throw new Error('These meshes use incompatible units.')
  const meshes = [before, after]
  const min = [Infinity, Infinity, Infinity]
  const max = [-Infinity, -Infinity, -Infinity]
  for (const mesh of meshes) {
    if (!mesh.center) throw new Error('The mesh has no origin.')
    for (let i = 0; i < 3; i++) {
      min[i] = Math.min(min[i], mesh.center[i] - mesh.dimensions[i] / 2)
      max[i] = Math.max(max[i], mesh.center[i] + mesh.dimensions[i] / 2)
    }
  }
  const scale = Math.max(...max.map((value, i) => value - min[i]))
  for (const mesh of meshes) {
    const ratio = Math.max(...mesh.dimensions) / scale
    const shift = mesh.center!.map((value, i) => (2 * value - min[i] - max[i]) / scale)
    for (let i = 0; i < mesh.positions.length; i++) mesh.positions[i] = mesh.positions[i] * ratio + shift[i % 3]
  }
  const a = index(before.positions)
  const b = index(after.positions)
  const matchedA = new Uint8Array(a.offsets.length)
  const matchedB = new Uint8Array(b.offsets.length)
  let i = 0, j = 0, matches = 0
  while (i < a.offsets.length && j < b.offsets.length) {
    const delta = compare(a.keys, a.offsets[i], b.keys, b.offsets[j])
    if (delta === 0) {
      matchedA[a.offsets[i] / 9] = matchedB[b.offsets[j] / 9] = 1
      matches++
    }
    if (delta <= 0) i++
    if (delta >= 0) j++
  }
  const same = new Float32Array(matches * 9)
  const removed = new Float32Array(before.positions.length - same.length)
  const added = new Float32Array(after.positions.length - same.length)
  let shared = 0, lost = 0, gained = 0
  for (let face = 0; face < matchedA.length; face++) {
    for (let k = face * 9; k < face * 9 + 9; k++) {
      if (matchedA[face]) same[shared++] = before.positions[k]
      else removed[lost++] = before.positions[k]
    }
  }
  for (let face = 0; face < matchedB.length; face++) {
    if (!matchedB[face]) for (let k = face * 9; k < face * 9 + 9; k++) added[gained++] = after.positions[k]
  }
  return { before: summary(before), after: summary(after), same, removed, added }
}
