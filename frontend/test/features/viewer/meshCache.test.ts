import { expect, test } from 'bun:test'
import { cacheMesh, cachedMesh } from '../../../src/features/viewer/meshCache'
import type { MeshData } from '../../../src/features/viewer/meshPreview'

const mesh = (n: number) => ({ triangles: n }) as unknown as MeshData

test('keeps the five most recently used meshes', () => {
  for (let i = 1; i <= 5; i++) cacheMesh(`k${i}`, mesh(i))
  expect(cachedMesh('k1')?.triangles).toBe(1)
  cacheMesh('k6', mesh(6))
  expect(cachedMesh('k2')).toBeUndefined()
  expect(cachedMesh('k1')?.triangles).toBe(1)
  expect(cachedMesh('k6')?.triangles).toBe(6)
})
