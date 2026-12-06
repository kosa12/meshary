import type { Occt } from 'occt-import-js'
import { MAX_SOURCE_TRIANGLES, TRIANGLE_LIMIT_MESSAGE } from './meshPreview'

// OpenCascade tessellates the B-rep in millimeters. Nothing in the file is fetched or executed.
export function stepPositions(occt: Occt, data: ArrayBuffer) {
  const bytes = new Uint8Array(data)
  if (!/^\s*ISO-10303-21\s*;/.test(new TextDecoder('latin1').decode(bytes.subarray(0, 512)))) {
    throw new Error('This file is not a STEP (ISO 10303-21) file.')
  }
  let result: ReturnType<Occt['ReadStepFile']>
  try {
    result = occt.ReadStepFile(bytes, null)
  } catch {
    throw new Error('The STEP file could not be read. It may be damaged or unsupported.')
  }
  if (!result?.success) throw new Error('The STEP file could not be read. It may be damaged or unsupported.')

  let triangles = 0
  for (const mesh of result.meshes) {
    triangles += mesh.index.array.length / 3
    if (triangles > MAX_SOURCE_TRIANGLES) throw new Error(TRIANGLE_LIMIT_MESSAGE)
  }
  if (triangles === 0) throw new Error('The STEP file contains no solid geometry to preview.')
  const positions = new Float32Array(triangles * 9)
  let written = 0
  for (const { attributes, index } of result.meshes) {
    const source = attributes.position.array
    for (let i = 0; i < index.array.length; i++) {
      const vertex = index.array[i] * 3
      if (!(vertex >= 0 && vertex + 2 < source.length)) throw new Error('The STEP tessellation is invalid.')
      positions[written++] = source[vertex]
      positions[written++] = source[vertex + 1]
      positions[written++] = source[vertex + 2]
    }
  }
  return positions
}
