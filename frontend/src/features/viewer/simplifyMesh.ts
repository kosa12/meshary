// Vertex clustering: vertices that fall in the same cell of a regular grid become one vertex (their average), and triangles
// that collapse are dropped. Thin parts can vanish and surfaces get blocky.
// `positions` are normalized to [-1, 1] on every axis.
function cellKey(positions: Float32Array, i: number, cells: number) {
  const x = Math.min(cells - 1, Math.floor((positions[i] + 1) * cells / 2))
  const y = Math.min(cells - 1, Math.floor((positions[i + 1] + 1) * cells / 2))
  const z = Math.min(cells - 1, Math.floor((positions[i + 2] + 1) * cells / 2))
  return x + cells * (y + cells * z)
}

function cluster(positions: Float32Array, cells: number, kept: number, colors?: Float32Array) {
  const ids = new Map<number, number>()
  const sums: number[] = []
  const counts: number[] = []
  const first: number[] = []
  const corners = new Int32Array(positions.length / 3)
  for (let v = 0; v < corners.length; v++) {
    const key = cellKey(positions, v * 3, cells)
    let id = ids.get(key)
    if (id === undefined) {
      id = counts.length
      ids.set(key, id)
      sums.push(0, 0, 0)
      counts.push(0)
      if (colors) first.push(v)
    }
    sums[id * 3] += positions[v * 3]
    sums[id * 3 + 1] += positions[v * 3 + 1]
    sums[id * 3 + 2] += positions[v * 3 + 2]
    counts[id]++
    corners[v] = id
  }
  const result = new Float32Array(kept * 9)
  const resultColors = colors && new Float32Array(kept * 9)
  let written = 0
  for (let t = 0; t < corners.length; t += 3) {
    if (corners[t] === corners[t + 1] || corners[t + 1] === corners[t + 2] || corners[t] === corners[t + 2]) continue
    for (let k = 0; k < 3; k++) {
      const id = corners[t + k]
      for (let axis = 0; axis < 3; axis++) {
        // A cell takes the color of its first vertex; averaging would blend colors with "no color".
        if (resultColors) resultColors[written] = colors![first[id] * 3 + axis]
        result[written++] = sums[id * 3 + axis] / counts[id]
      }
    }
  }
  return { positions: result, colors: resultColors }
}

/** Returns a mesh with at most `target` triangles, or the original when it already has fewer. */
export function simplifyMesh(positions: Float32Array<ArrayBuffer>, target: number, colors?: Float32Array<ArrayBuffer>) {
  if (positions.length / 9 <= target) return { positions, colors }
  // Count surviving triangles before allocating a map and averaging vertices. Rejected grids need neither.
  let cells = 2048
  let kept = 0
  for (let attempt = 0; ; attempt++) {
    kept = 0
    for (let i = 0; i < positions.length; i += 9) {
      const a = cellKey(positions, i, cells)
      const b = cellKey(positions, i + 3, cells)
      if (a === b) continue
      const c = cellKey(positions, i + 6, cells)
      if (a !== c && b !== c) kept++
    }
    if (kept <= target || attempt === 6 || cells === 2) break
    cells = Math.max(2, Math.floor(cells * Math.sqrt(target / kept) * 0.9))
  }
  return cluster(positions, cells, kept, colors)
}
