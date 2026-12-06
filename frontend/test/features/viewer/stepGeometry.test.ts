import { describe, expect, test } from 'bun:test'
import { readFileSync } from 'node:fs'
import occtimportjs from 'occt-import-js'
import { normalizeMesh } from '../../../src/features/viewer/meshGeometry'
import { MAX_SOURCE_TRIANGLES, meshFormat } from '../../../src/features/viewer/meshPreview'
import { stepMesh } from '../../../src/features/viewer/stepGeometry'

// Reads a sample from the pinned dependency instead of vendoring third-party CAD files.
const sample = readFileSync('node_modules/occt-import-js/test/testfiles/cube-10x10mm/Cube 10x10.stp')
const buffer = (bytes: Uint8Array) => bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer
const text = (value: string) => buffer(new TextEncoder().encode(value))
const occt = await occtimportjs()

describe('STEP previews', () => {
  test('tessellates a cube into millimeter dimensions', () => {
    const mesh = normalizeMesh(stepMesh(occt, buffer(sample)).positions, 'mm')
    expect(mesh.unit).toBe('mm')
    expect(mesh.triangles).toBeGreaterThanOrEqual(12)
    for (const size of mesh.dimensions) expect(size).toBeCloseTo(10, 3)
  })

  test('rejects files that are not STEP, are damaged, or hold no solids', () => {
    expect(() => stepMesh(occt, text('solid not step'))).toThrow('not a STEP')
    const damaged = sample.subarray(0, Math.floor(sample.length / 3))
    expect(() => stepMesh(occt, buffer(damaged))).toThrow(/could not be read|no solid geometry/)
    const empty = 'ISO-10303-21;\nHEADER;\nENDSEC;\nDATA;\nENDSEC;\nEND-ISO-10303-21;\n'
    expect(() => stepMesh(occt, text(empty))).toThrow(/could not be read|no solid geometry/)
  })

  test('bounds triangle counts from the tessellator', () => {
    const fake = { ReadStepFile: () => ({
      success: true,
      meshes: [{ attributes: { position: { array: [0, 0, 0] } }, index: { array: new Array((MAX_SOURCE_TRIANGLES + 1) * 3).fill(0) } }],
    }) }
    expect(() => stepMesh(fake, text('ISO-10303-21;'))).toThrow('2,000,000')
    const outOfRange = { ReadStepFile: () => ({
      success: true, meshes: [{ attributes: { position: { array: [0, 0, 0] } }, index: { array: [0, 1, 2] } }],
    }) }
    expect(() => stepMesh(outOfRange, text('ISO-10303-21;'))).toThrow('invalid')
  })

  test('reads part and face colors, and none when the file has none', () => {
    const positions = [0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0]
    const reply = (meshes: object[]) => ({ ReadStepFile: () => ({ success: true, meshes }) })
    const mesh = { attributes: { position: { array: positions } }, index: { array: [0, 1, 2, 1, 3, 2] } }
    expect(stepMesh(reply([mesh]), text('ISO-10303-21;')).colors).toBeUndefined()
    const painted = stepMesh(reply([{
      ...mesh, color: [1, 0, 0], brep_faces: [{ first: 0, last: 0, color: null }, { first: 1, last: 1, color: [0, 0, 1] }],
    }]), text('ISO-10303-21;'))
    expect(Array.from(painted.colors!.slice(0, 3))).toEqual([1, 0, 0])
    expect(Array.from(painted.colors!.slice(9, 12))).toEqual([0, 0, 1])
    const partly = stepMesh(reply([{ ...mesh, brep_faces: [{ first: 1, last: 1, color: [0, 1, 0] }] }]), text('ISO-10303-21;'))
    expect(Array.from(partly.colors!.slice(0, 3))).toEqual([-1, -1, -1])
    expect(Array.from(partly.colors!.slice(9, 12))).toEqual([0, 1, 0])
  })

  test('offers previews for STEP and STP extensions', () => {
    expect(meshFormat('cad/Part.STEP')).toBe('step')
    expect(meshFormat('part.stp')).toBe('step')
  })
})
