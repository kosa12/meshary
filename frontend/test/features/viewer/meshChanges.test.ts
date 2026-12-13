import { expect, test } from 'bun:test'
import { normalizeMesh } from '../../../src/features/viewer/meshGeometry'
import { compareMeshes } from '../../../src/features/viewer/meshChanges'

const face = [0,0,0, 1,0,0, 0,1,0]
const reversed = [0,1,0, 1,0,0, 0,0,0]
const other = [0,0,0, 0,0,2, 0,1,0]
const mesh = (...faces: number[][]) => normalizeMesh(faces.flat(), 'mm')

test('compares in file coordinates even when bounds change, ignoring order and winding', () => {
  const result = compareMeshes(mesh(face), mesh(other, reversed))
  expect(result.same.length).toBe(9)
  expect(result.added.length).toBe(9)
  expect(result.removed.length).toBe(0)
  expect(result.after.dimensions).toEqual([1, 1, 2])
})

test('matches repeated faces once and preserves changes of scale or location', () => {
  const result = compareMeshes(mesh(face, face, other), mesh(other, reversed))
  expect(result.same.length).toBe(18)
  expect(result.removed.length).toBe(9)
  for (const next of [face.map(x => x * 2), face.map(x => x + 5)]) {
    const changed = compareMeshes(mesh(face), mesh(next))
    expect(changed.same.length).toBe(0)
    expect(changed.added.length).toBe(9)
    expect(changed.removed.length).toBe(9)
  }
})
