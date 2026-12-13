import { checkPreviewSize, MAX_SOURCE_TRIANGLES, MAX_TRIANGLES, SIMPLIFIED_TRIANGLES, TRIANGLE_LIMIT_MESSAGE, type MeshData, type ParsedFormat, type Plate, type ThreeMfInfo } from './meshPreview'
import { simplifyMesh } from './simplifyMesh'
import { parseThreeMf } from './threeMf'

const decoder = new TextDecoder('utf-8', { fatal: true })

function decode(data: ArrayBuffer) {
  try {
    return decoder.decode(data)
  } catch {
    throw new Error('This file contains invalid mesh data.')
  }
}

function checkTriangleLimit(count: number) {
  if (count > MAX_SOURCE_TRIANGLES) throw new Error(TRIANGLE_LIMIT_MESSAGE)
}

function stlPositions(data: ArrayBuffer) {
  if (data.byteLength < 84) throw new Error('The STL file is incomplete.')
  const view = new DataView(data)
  const binaryFaces = view.getUint32(80, true)
  const binarySize = 84 + 50 * binaryFaces
  // Some exporters pad a binary STL; extra bytes are fine unless the file clearly is ASCII ("solid" followed by a facet).
  const looksAscii = /^\s*solid[\s\S]*\bfacet\b/.test(new TextDecoder('latin1').decode(new Uint8Array(data, 0, Math.min(data.byteLength, 1024))))
  if (data.byteLength === binarySize || (data.byteLength > binarySize && !looksAscii)) {
    checkTriangleLimit(binaryFaces)
    // Skip the stored normals and attributes. The viewer recomputes normals from the final mesh.
    const positions = new Float32Array(binaryFaces * 9)
    let at = 0
    for (let face = 84; face < binarySize; face += 50) {
      for (let offset = 12; offset < 48; offset += 4) positions[at++] = view.getFloat32(face + offset, true)
    }
    return positions
  }

  const text = decode(data).trimStart()
  if (!/^solid(?:\s|$)/.test(text) || text.includes('\0')) {
    throw new Error('The STL header or binary face count is invalid.')
  }
  let triangles = 0
  let vertices: number | undefined
  let inSolid = false
  const positions: number[] = []
  for (const [, token, rest] of text.matchAll(/^[ \t]*(solid|endsolid|facet|vertex|endfacet)\b([^\r\n]*)/gm)) {
    switch (token) {
      case 'solid':
        if (inSolid) throw new Error('The STL has an unclosed solid.')
        inSolid = true
        break
      case 'facet':
        if (!inSolid || vertices !== undefined) throw new Error('The STL has an invalid facet.')
        vertices = 0
        checkTriangleLimit(++triangles)
        break
      case 'vertex': {
        const coordinates = rest.trim().split(/\s+/).map(Number)
        if (vertices === undefined || coordinates.length !== 3 ||
            coordinates.some((coordinate) => !Number.isFinite(coordinate))) {
          throw new Error('The STL has an invalid vertex.')
        }
        if (vertices === 3) throw new Error('Each STL facet must contain three vertices.')
        positions.push(coordinates[0], coordinates[1], coordinates[2])
        vertices++
        break
      }
      case 'endfacet':
        if (vertices !== 3) throw new Error('Each STL facet must contain three vertices.')
        vertices = undefined
        break
      case 'endsolid':
        if (!inSolid || vertices !== undefined) throw new Error('The STL has an incomplete solid.')
        inSolid = false
        break
    }
  }
  if (inSolid || !triangles) throw new Error('The STL has no complete triangle mesh.')
  return new Float32Array(positions)
}

function objPositions(data: ArrayBuffer) {
  const text = decode(data).replace(/\r\n/g, '\n').replace(/\\\n/g, '')
  const points: number[] = []
  const corners: number[] = []
  let vertices = 0
  let triangles = 0
  // Resolve relative indices at the face, before later vertices change their meaning.
  for (const [, directive, content] of text.matchAll(/^[ \t]*(v|f)[ \t]+([^\r\n#]*)/gm)) {
    if (content.length > 16_384) throw new Error('The OBJ has a vertex or face line that is too long to preview.')
    const values = content.trim().split(/\s+/)
    if (directive === 'v') {
      const coordinates = values.slice(0, 3).map(Number)
      if (coordinates.length !== 3 || coordinates.some((value) => !Number.isFinite(value))) {
        throw new Error('The OBJ has an invalid vertex.')
      }
      if (++vertices > MAX_SOURCE_TRIANGLES * 3) throw new Error('The OBJ has too many vertices to preview.')
      points.push(coordinates[0], coordinates[1], coordinates[2])
    } else {
      if (values.length < 3) throw new Error('Each OBJ face needs at least three vertices.')
      triangles += values.length - 2
      checkTriangleLimit(triangles)
      const indices = values.map((value) => {
        const slash = value.indexOf('/')
        const index = slash < 0 ? value : value.slice(0, slash)
        const position = Number(index)
        if (!/^[+-]?\d+$/.test(index) || !position || Math.abs(position) > vertices) {
          throw new Error('The OBJ refers to a vertex outside the file.')
        }
        return (position < 0 ? vertices + position : position - 1) * 3
      })
      for (let i = 2; i < indices.length; i++) corners.push(indices[0], indices[i - 1], indices[i])
    }
  }
  if (!triangles) throw new Error('The OBJ contains no polygon faces to preview.')
  const positions = new Float32Array(triangles * 9)
  let at = 0
  for (const index of corners) {
    positions[at++] = points[index]
    positions[at++] = points[index + 1]
    positions[at++] = points[index + 2]
  }
  return positions
}

function hasSurface(positions: Float32Array) {
  for (let i = 0; i < positions.length; i += 9) {
    const ax = positions[i + 3] - positions[i]
    const ay = positions[i + 4] - positions[i + 1]
    const az = positions[i + 5] - positions[i + 2]
    const bx = positions[i + 6] - positions[i]
    const by = positions[i + 7] - positions[i + 1]
    const bz = positions[i + 8] - positions[i + 2]
    if (ay * bz !== az * by || az * bx !== ax * bz || ax * by !== ay * bx) return true
  }
  return false
}

export function parseMesh(format: ParsedFormat, data: ArrayBuffer): MeshData {
  checkPreviewSize(data.byteLength)
  const threeMf = format === '3mf' ? parseThreeMf(data) : undefined
  const original = threeMf?.positions ?? (format === 'stl' ? stlPositions(data) : objPositions(data))
  return normalizeMesh(original, threeMf ? 'mm' : null, threeMf?.info, threeMf?.colors, true)
}

/** Only parsers that own their entire vertex buffer may normalize in place. */
export function normalizeMesh(original: ArrayLike<number>, unit: MeshData['unit'], threeMf?: ThreeMfInfo,
  colors?: Float32Array<ArrayBuffer>, inPlace = false): MeshData {
  if (original.length === 0 || original.length % 9 !== 0) throw new Error('This file has no complete triangle mesh.')
  const triangles = original.length / 9
  checkTriangleLimit(triangles)

  let minX = Infinity, minY = Infinity, minZ = Infinity
  let maxX = -Infinity, maxY = -Infinity, maxZ = -Infinity
  for (let i = 0; i < original.length; i += 3) {
    const x = original[i], y = original[i + 1], z = original[i + 2]
    minX = Math.min(minX, x)
    minY = Math.min(minY, y)
    minZ = Math.min(minZ, z)
    maxX = Math.max(maxX, x)
    maxY = Math.max(maxY, y)
    maxZ = Math.max(maxZ, z)
  }
  const dimensions: MeshData['dimensions'] = [maxX - minX, maxY - minY, maxZ - minZ]
  const scale = Math.max(...dimensions)
  if (!Number.isFinite(scale)) throw new Error('The mesh contains a non-finite vertex.')
  if (scale === 0) throw new Error('All mesh vertices are at the same point.')

  const positions = inPlace && original instanceof Float32Array && original.buffer instanceof ArrayBuffer
    ? original as Float32Array<ArrayBuffer> : new Float32Array(original.length)
  for (let i = 0; i < original.length; i += 3) {
    positions[i] = (2 * (original[i] - minX) - dimensions[0]) / scale
    positions[i + 1] = (2 * (original[i + 1] - minY) - dimensions[1]) / scale
    positions[i + 2] = (2 * (original[i + 2] - minZ) - dimensions[2]) / scale
  }
  if (!hasSurface(positions)) throw new Error('The mesh contains no triangles with a surface.')
  const plates = threeMf?.plates ?? []
  const simplified = triangles <= MAX_TRIANGLES ? { positions, colors, plates }
    : plates.length > 0 ? simplifyByPlate(positions, colors, plates) : { ...simplifyMesh(positions, SIMPLIFIED_TRIANGLES, colors), plates }
  const shown = simplified.positions
  if (shown.length === 0) throw new Error('The mesh is too fine to simplify for a preview.')
  return {
    center: [(minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2],
    positions: shown, colors: simplified.colors, dimensions, radius: Math.hypot(...dimensions) / scale, triangles,
    simplifiedTo: shown === positions ? undefined : shown.length / 9, unit, threeMf: threeMf && { ...threeMf, plates: simplified.plates },
  }
}

/** Simplifies each plate on its own, so every plate stays one run of triangles; the triangles on no plate follow. */
function simplifyByPlate(positions: Float32Array<ArrayBuffer>, colors: Float32Array<ArrayBuffer> | undefined, plates: Plate[]) {
  const total = positions.length / 9
  const end = plates.reduce((last, plate) => Math.max(last, plate.start + plate.count), 0)
  const runs = [...plates, { start: end, count: total - end }].map(({ start, count }) => {
    const target = Math.max(12, Math.floor(SIMPLIFIED_TRIANGLES * count / total))
    return simplifyMesh(positions.subarray(start * 9, (start + count) * 9), target, colors?.subarray(start * 9, (start + count) * 9))
  })
  const length = runs.reduce((sum, run) => sum + run.positions.length, 0)
  const joined = new Float32Array(length)
  const joinedColors = colors && new Float32Array(length)
  let at = 0
  const moved = runs.map((run) => {
    joined.set(run.positions, at)
    if (joinedColors && run.colors) joinedColors.set(run.colors, at)
    const start = at / 9
    at += run.positions.length
    return { start, count: run.positions.length / 9 }
  })
  return { positions: joined, colors: joinedColors, plates: plates.map((plate, i) => ({ ...plate, ...moved[i] })) }
}

/** One plate of a slicer project as its own mesh: framed on its own, with its own size in millimeters. */
export function plateMesh(mesh: MeshData, plate: Plate): MeshData {
  const from = plate.start * 9
  const to = (plate.start + plate.count) * 9
  const part = normalizeMesh(mesh.positions.subarray(from, to), mesh.unit, undefined, mesh.colors?.slice(from, to))
  // Positions span [-1, 1] over the whole file's largest side, so a length of 2 is that side in millimeters.
  const millimeters = Math.max(...mesh.dimensions) / 2
  return {
    ...part, dimensions: part.dimensions.map((value) => value * millimeters) as MeshData['dimensions'],
    triangles: plate.triangles, simplifiedTo: mesh.simplifiedTo === undefined ? undefined : plate.count,
  }
}
