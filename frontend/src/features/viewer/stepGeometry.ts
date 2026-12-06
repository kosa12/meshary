import type { Occt } from 'occt-import-js'
import { MAX_SOURCE_TRIANGLES, TRIANGLE_LIMIT_MESSAGE } from './meshPreview'

// OpenCascade tessellates the B-rep in millimeters. Nothing in the file is fetched or executed.
/** Triangle corners as positions, plus the colors the STEP file gives (-1 where it gives none). */
export function stepMesh(occt: Occt, data: ArrayBuffer) {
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
  let colors: Float32Array<ArrayBuffer> | undefined
  const paint = (first: number, last: number, color: ArrayLike<number>) => {
    colors ??= new Float32Array(triangles * 9).fill(-1)
    for (let corner = first * 9; corner < (last + 1) * 9; corner += 3) {
      for (let axis = 0; axis < 3; axis++) colors[corner + axis] = color[axis]
    }
  }
  let written = 0
  for (const { attributes, index, color, brep_faces } of result.meshes) {
    const start = written / 9
    const source = attributes.position.array
    for (let i = 0; i < index.array.length; i++) {
      const vertex = index.array[i] * 3
      if (!(vertex >= 0 && vertex + 2 < source.length)) throw new Error('The STEP tessellation is invalid.')
      positions[written++] = source[vertex]
      positions[written++] = source[vertex + 1]
      positions[written++] = source[vertex + 2]
    }
    // A part's own color first, then faces that were colored on their own.
    if (color?.length === 3) paint(start, written / 9 - 1, color)
    for (const face of brep_faces ?? []) {
      if (face.color?.length === 3 && face.first >= 0 && face.last >= face.first && start + face.last < written / 9) {
        paint(start + face.first, start + face.last, face.color)
      }
    }
  }
  return { positions, colors }
}
