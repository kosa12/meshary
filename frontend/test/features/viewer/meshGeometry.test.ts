import { describe, expect, test } from 'bun:test'
import { parseMesh } from '../../../src/features/viewer/meshGeometry'
import {
  checkPreviewSize, extractionReport, MAX_PREVIEW_BYTES, MAX_TRIANGLES, meshFormat, PARSER_VERSION,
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
    expect(() => checkPreviewSize(MAX_PREVIEW_BYTES + 1)).toThrow('16 MiB')
    expect(() => parseMesh('stl', binaryStl(MAX_TRIANGLES + 1))).toThrow('250,000')
    expect(() => parseMesh('obj', encode(quad + 'f 1 2 3 4\n'.repeat(MAX_TRIANGLES / 2 + 1)))).toThrow('250,000')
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
