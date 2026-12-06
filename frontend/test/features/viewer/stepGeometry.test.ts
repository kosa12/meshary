import { describe, expect, test } from 'bun:test'
import { readFileSync } from 'node:fs'
import occtimportjs from 'occt-import-js'
import { normalizeMesh } from '../../../src/features/viewer/meshGeometry'
import { MAX_SOURCE_TRIANGLES, meshFormat } from '../../../src/features/viewer/meshPreview'
import { stepPositions } from '../../../src/features/viewer/stepGeometry'

// Reads a sample from the pinned dependency instead of vendoring third-party CAD files.
const sample = readFileSync('node_modules/occt-import-js/test/testfiles/cube-10x10mm/Cube 10x10.stp')
const buffer = (bytes: Uint8Array) => bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer
const text = (value: string) => buffer(new TextEncoder().encode(value))
const occt = await occtimportjs()

describe('STEP previews', () => {
  test('tessellates a cube into millimeter dimensions', () => {
    const mesh = normalizeMesh(stepPositions(occt, buffer(sample)), 'mm')
    expect(mesh.unit).toBe('mm')
    expect(mesh.triangles).toBeGreaterThanOrEqual(12)
    for (const size of mesh.dimensions) expect(size).toBeCloseTo(10, 3)
  })

  test('rejects files that are not STEP, are damaged, or hold no solids', () => {
    expect(() => stepPositions(occt, text('solid not step'))).toThrow('not a STEP')
    const damaged = sample.subarray(0, Math.floor(sample.length / 3))
    expect(() => stepPositions(occt, buffer(damaged))).toThrow(/could not be read|no solid geometry/)
    const empty = 'ISO-10303-21;\nHEADER;\nENDSEC;\nDATA;\nENDSEC;\nEND-ISO-10303-21;\n'
    expect(() => stepPositions(occt, text(empty))).toThrow(/could not be read|no solid geometry/)
  })

  test('bounds triangle counts from the tessellator', () => {
    const fake = { ReadStepFile: () => ({
      success: true,
      meshes: [{ attributes: { position: { array: [0, 0, 0] } }, index: { array: new Array((MAX_SOURCE_TRIANGLES + 1) * 3).fill(0) } }],
    }) }
    expect(() => stepPositions(fake, text('ISO-10303-21;'))).toThrow('2,000,000')
    const outOfRange = { ReadStepFile: () => ({
      success: true, meshes: [{ attributes: { position: { array: [0, 0, 0] } }, index: { array: [0, 1, 2] } }],
    }) }
    expect(() => stepPositions(outOfRange, text('ISO-10303-21;'))).toThrow('invalid')
  })

  test('offers previews for STEP and STP extensions', () => {
    expect(meshFormat('cad/Part.STEP')).toBe('step')
    expect(meshFormat('part.stp')).toBe('step')
  })
})
