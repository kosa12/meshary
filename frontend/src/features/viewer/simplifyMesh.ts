// Vertex clustering: vertices that fall in the same cell of a regular grid become one vertex (their average), and triangles
// that collapse are dropped. One pass over the data, so it is fast, but thin parts can vanish and surfaces get blocky.
// `positions` are normalized to [-1, 1] on every axis.
function cluster(positions: Float32Array, cells: number, colors?: Float32Array) {
  const ids = new Map<number, number>()
  const sums: number[] = []
  const counts: number[] = []
  const first: number[] = []
  const corners = new Int32Array(positions.length / 3)
  for (let v = 0; v < corners.length; v++) {
    const cell = (axis: number) => Math.min(cells - 1, Math.floor((positions[v * 3 + axis] + 1) * cells / 2))
    const key = cell(0) + cells * (cell(1) + cells * cell(2))
    let id = ids.get(key)
    if (id === undefined) {
      id = counts.length
      ids.set(key, id)
      sums.push(0, 0, 0)
      counts.push(0)
      first.push(v)
    }
    sums[id * 3] += positions[v * 3]
    sums[id * 3 + 1] += positions[v * 3 + 1]
    sums[id * 3 + 2] += positions[v * 3 + 2]
    counts[id]++
    corners[v] = id
  }
  let kept = 0
  for (let t = 0; t < corners.length; t += 3) {
    if (corners[t] !== corners[t + 1] && corners[t + 1] !== corners[t + 2] && corners[t] !== corners[t + 2]) kept++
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
  let cells = 2048
  let best = cluster(positions, cells, colors)
  // A surface's triangle count falls with the square of the grid resolution, so steer the next try by that.
  for (let attempt = 0; attempt < 6 && best.positions.length / 9 > target; attempt++) {
    cells = Math.max(2, Math.floor(cells * Math.sqrt(target / (best.positions.length / 9)) * 0.9))
    best = cluster(positions, cells, colors)
  }
  return best as { positions: Float32Array<ArrayBuffer>; colors?: Float32Array<ArrayBuffer> }
}
