import { describe, expect, test } from 'bun:test'
import { normalizeMesh, parseMesh } from '../../../src/features/viewer/meshGeometry'
import {
  checkPreviewSize, extractionReport, MAX_PREVIEW_BYTES, MAX_SOURCE_TRIANGLES, SIMPLIFIED_TRIANGLES, meshFormat, PARSER_VERSION,
} from '../../../src/features/viewer/meshPreview'

const encode = (text: string) => new TextEncoder().encode(text).buffer
const stl = `solid part
facet normal 0 0 1
  outer loop
    vertex 10 20 30
    vertex 14 20 30
    vertex 10 22 30
  endloop
endfacet
endsolid part
`
const quad = 'v 0 0 0\nv 3 0 0\nv 3 2 0\nv 0 2 0\n'

function binaryStl(faceCount = 1) {
  const buffer = new ArrayBuffer(84 + 50 * faceCount)
  new Uint8Array(buffer).set(new TextEncoder().encode('solid binary header'))
  const view = new DataView(buffer)
  view.setUint32(80, faceCount, true)
  const positions = [0, 0, 0, 7, 0, 0, 0, 5, 0]
  positions.forEach((value, index) => view.setFloat32(96 + index * 4, value, true))
  return buffer
}

describe('mesh previews', () => {
  test('reads ASCII STL dimensions in file units and normalizes rendering coordinates', () => {
    const mesh = parseMesh('stl', encode(stl))
    expect(mesh.dimensions).toEqual([4, 2, 0])
    expect(mesh.triangles).toBe(1)
    expect([...mesh.positions]).toEqual([-1, -0.5, 0, 1, -0.5, 0, -1, 0.5, 0])
  })

  test('reads binary STL even when the binary header begins with solid', () => {
    const mesh = parseMesh('stl', binaryStl())
    expect(mesh.triangles).toBe(1)
    expect(mesh.dimensions).toEqual([7, 5, 0])
  })

  test('triangulates OBJ polygons with relative indices and discards material references', () => {
    const mesh = parseMesh('obj', encode(`mtllib https://invalid.example/materials.mtl\n${quad}
usemtl external
f -4/1/1 -3/2/1 -2/3/1 -1/4/1 # comment
`))
    expect(mesh.dimensions).toEqual([3, 2, 0])
    expect(mesh.triangles).toBe(2)
    expect(mesh.positions.length).toBe(18)
  })

  test('resolves OBJ faces before later vertices and preserves polygon winding', () => {
    const mesh = parseMesh('obj', encode(quad + 'f +1 -3/2 -2//4 -1\nv 100 200 300\n'))
    const explicit = parseMesh('obj', encode(quad + 'f 1 2 3\nf 1 3 4\n'))
    expect(mesh).toEqual(explicit)
    expect(mesh.dimensions).toEqual([3, 2, 0])
  })

  test('skips normals and attributes at each binary STL face boundary', () => {
    const data = binaryStl(2)
    const view = new DataView(data)
    view.setUint16(132, 65535, true)
    view.setFloat32(134, NaN, true)
    view.setFloat32(146, -3, true)
    view.setFloat32(178, 8, true)
    expect(parseMesh('stl', data).dimensions).toEqual([10, 5, 8])
    view.setFloat32(178, NaN, true)
    expect(() => parseMesh('stl', data)).toThrow('non-finite vertex')
  })

  test('reads multiple ASCII solids, rejects extra vertices and preserves caller-owned positions', () => {
    const mesh = parseMesh('stl', encode(stl + stl.replace('14 20 30', '2e1 20 30')))
    expect(mesh.dimensions).toEqual([10, 2, 0])
    expect(mesh.triangles).toBe(2)
    expect(() => parseMesh('stl', encode(stl.replace('endloop', 'vertex 0 0 0')))).toThrow('three vertices')
    const source = new Float32Array([0, 0, 0, 7, 0, 0, 0, 5, 0])
    const original = source.slice()
    expect(normalizeMesh(source, null).dimensions).toEqual([7, 5, 0])
    expect(source).toEqual(original)
  })

  test('normalizes before rounding high precision input and reuses owned float buffers only on request', () => {
    const source = [1e9, 0, 0, 1e9 + 1, 0, 0, 1e9, 1, 0]
    expect(normalizeMesh(source, 'mm').dimensions).toEqual([1, 1, 0])
    const owned = new Float32Array([0, 0, 0, 5, 0, 0, 0, 3, 0])
    const copy = normalizeMesh(owned, 'mm')
    const result = normalizeMesh(owned, 'mm', undefined, undefined, true)
    expect(result.positions).toBe(owned)
    expect(result).toEqual(copy)
  })

  test('accepts a binary STL with padding after the last face, but not an ASCII one with a wrong count', () => {
    const padded = new Uint8Array(binaryStl().byteLength + 17)
    padded.set(new Uint8Array(binaryStl()))
    expect(parseMesh('stl', padded.buffer).triangles).toBe(1)
    const ascii = new Uint8Array(encode(stl))
    expect(parseMesh('stl', ascii.buffer).triangles).toBe(1)
  })

  test('rejects invalid facet structure and suspicious binary counts', () => {
    expect(() => parseMesh('stl', encode(stl.replace('vertex 10 22 30', '')))).toThrow('three vertices')
    const truncated = binaryStl()
    new DataView(truncated).setUint32(80, 0xffffffff, true)
    expect(() => parseMesh('stl', truncated)).toThrow('invalid mesh data')
  })

  test('rejects malformed, non-finite, and degenerate meshes', () => {
    expect(() => parseMesh('obj', encode(quad + 'f 1 2 0\n'))).toThrow('outside the file')
    expect(() => parseMesh('obj', encode(quad + 'f 1 2 5\n'))).toThrow('outside the file')
    expect(() => parseMesh('obj', encode(quad + 'l 1 2\n'))).toThrow('no polygon faces')
    expect(() => parseMesh('stl', encode(stl.replace('14 20 30', '1e100 20 30')))).toThrow('non-finite vertex')
    expect(() => parseMesh('obj', encode('v 0 0 0\nv 1 0 0\nv 2 0 0\nf 1 2 3\n'))).toThrow('with a surface')
  })

  test('bounds file bytes, face complexity and binary allocations', () => {
    expect(() => checkPreviewSize(0)).toThrow('empty')
    expect(() => checkPreviewSize(MAX_PREVIEW_BYTES + 1)).toThrow('64 MiB')
    // A binary STL with more faces than the limit is larger than the byte limit, so the count in its header is what counts.
    const lying = binaryStl()
    new DataView(lying).setUint32(80, MAX_SOURCE_TRIANGLES + 1, true)
    expect(() => parseMesh('stl', lying)).toThrow('invalid mesh data')
    expect(() => parseMesh('obj', encode(quad + 'f 1 2 3 4\n'.repeat(MAX_SOURCE_TRIANGLES / 2 + 1)))).toThrow('2,000,000')
  })

  test('simplifies meshes above the preview limit by vertex clustering and says what the file really has', () => {
    const side = 740
    const grid = new Float32Array(side * side * 18)
    let at = 0
    const point = (x: number, y: number) => { grid[at++] = x; grid[at++] = y; grid[at++] = Math.sin(x / 40) }
    for (let x = 0; x < side; x++) for (let y = 0; y < side; y++) {
      point(x, y); point(x + 1, y); point(x, y + 1)
      point(x + 1, y); point(x + 1, y + 1); point(x, y + 1)
    }
    const mesh = normalizeMesh(grid, 'mm')
    expect(mesh.triangles).toBe(side * side * 2)
    expect(mesh.simplifiedTo).toBe(mesh.positions.length / 9)
    expect(mesh.simplifiedTo!).toBeLessThanOrEqual(SIMPLIFIED_TRIANGLES)
    expect(mesh.simplifiedTo!).toBeGreaterThan(1000)
    expect(mesh.dimensions[0]).toBe(side)
    expect(mesh.positions.every((value) => Math.abs(value) <= 1)).toBe(true)
    const small = normalizeMesh(grid.subarray(0, 9 * 1000), 'mm')
    expect(small.simplifiedTo).toBeUndefined()
    expect(small.triangles).toBe(1000)
  })

  test('simplifies a slicer project plate by plate, so each plate stays one run of triangles', () => {
    const side = 740
    const grid = new Float32Array(side * side * 18)
    let at = 0
    const point = (x: number, y: number) => { grid[at++] = x; grid[at++] = y; grid[at++] = Math.sin(x / 40) }
    for (let x = 0; x < side; x++) for (let y = 0; y < side; y++) {
      point(x, y); point(x + 1, y); point(x, y + 1)
      point(x + 1, y); point(x + 1, y + 1); point(x, y + 1)
    }
    const half = side * side
    const plate = (id: number, start: number) => ({ id, name: null, image: null, start, count: half, triangles: half })
    const info = { application: null, title: null, designer: null, license: null, objects: 2, slicer: null, thumbnail: null, plates: [plate(1, 0), plate(2, half)] }
    const mesh = normalizeMesh(grid, 'mm', info)
    const [first, second] = mesh.threeMf!.plates
    expect(mesh.simplifiedTo!).toBeLessThanOrEqual(SIMPLIFIED_TRIANGLES)
    expect(first.start).toBe(0)
    expect(second.start).toBe(first.count)
    expect(first.count + second.count).toBe(mesh.simplifiedTo!)
    expect(first.triangles).toBe(half)
    // The first plate is the left half of the grid (x up to 370 of 740), the second the right half.
    const xs = (from: number, count: number) => Array.from(mesh.positions.slice(from * 9, (from + count) * 9)).filter((_, i) => i % 3 === 0)
    expect(Math.max(...xs(first.start, first.count))).toBeLessThanOrEqual(0.01)
    expect(Math.min(...xs(second.start, second.count))).toBeGreaterThanOrEqual(-0.01)
  })

  test('keeps the colors with their vertices when simplifying', () => {
    const side = 740
    const grid = new Float32Array(side * side * 18)
    const colors = new Float32Array(grid.length)
    let at = 0
    const point = (x: number, y: number) => {
      colors[at] = x < side / 2 ? 1 : 0
      colors[at + 2] = x < side / 2 ? 0 : 1
      grid[at++] = x; grid[at++] = y; grid[at++] = 0
    }
    for (let x = 0; x < side; x++) for (let y = 0; y < side; y++) {
      point(x, y); point(x + 1, y); point(x, y + 1)
      point(x + 1, y); point(x + 1, y + 1); point(x, y + 1)
    }
    const mesh = normalizeMesh(grid, 'mm', undefined, colors)
    expect(mesh.simplifiedTo).toBeDefined()
    expect(mesh.colors!.length).toBe(mesh.positions.length)
    for (let i = 0; i < mesh.positions.length; i += 3) {
      // Normalized x is negative on the red half and positive on the blue half.
      if (mesh.positions[i] < -0.1) expect(mesh.colors![i]).toBe(1)
      if (mesh.positions[i] > 0.1) expect(mesh.colors![i + 2]).toBe(1)
    }
  })

  test('offers previews only for supported mesh and CAD extensions', () => {
    expect(meshFormat('parts/Part.STL')).toBe('stl')
    expect(meshFormat('part.obj')).toBe('obj')
    expect(meshFormat('Project.3MF')).toBe('3mf')
    expect(meshFormat('part.iges')).toBeUndefined()
    expect(meshFormat('obj')).toBeUndefined()
  })
})

describe('extraction reports', () => {
  test('summarize successful parses and failures for the server', () => {
    const mesh = parseMesh('obj', encode('v 0 0 0\nv 3 0 0\nv 3 2 0\nf 1 2 3\n'))
    expect(extractionReport(mesh)).toEqual({
      status: 'SUCCEEDED', parserVersion: PARSER_VERSION, dimensions: [3, 2, 0], unit: null, triangles: 1, objects: null,
    })
    const failed = extractionReport({ error: 'x'.repeat(300) })
    expect(failed.status).toBe('FAILED')
    expect('error' in failed && failed.error.length).toBe(200)
  })
})
