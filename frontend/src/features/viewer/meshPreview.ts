export const MAX_PREVIEW_BYTES = 64 * 1024 * 1024
// Meshes above MAX_TRIANGLES are shown simplified, down to SIMPLIFIED_TRIANGLES; above MAX_SOURCE_TRIANGLES they are refused.
export const MAX_TRIANGLES = 1_000_000
export const SIMPLIFIED_TRIANGLES = 500_000
export const MAX_SOURCE_TRIANGLES = 2_000_000
export const TRIANGLE_LIMIT_MESSAGE = `This file exceeds the ${MAX_SOURCE_TRIANGLES.toLocaleString('en-US')} triangle preview limit.`

export type MeshFormat = 'stl' | 'obj' | '3mf' | 'step'
export type ParsedFormat = Exclude<MeshFormat, 'step'>
export type MeshRequest = { url: string; sizeBytes: number; format: MeshFormat }
export type SlicerInfo = {
  printer: string | null
  printProfile: string | null
  layerHeight: number | null
  nozzle: string | null
  filaments: string[]
  printSeconds: number | null
  weightGrams: number | null
}
/** A slicer build plate. `start` and `count` locate its triangles in MeshData.positions, which keeps each plate together. */
export type Plate = { id: number; name: string | null; image: Uint8Array<ArrayBuffer> | null; start: number; count: number; triangles: number }
export type ThreeMfInfo = {
  application: string | null
  title: string | null
  designer: string | null
  license: string | null
  objects: number
  slicer: SlicerInfo | null
  thumbnail: Uint8Array<ArrayBuffer> | null
  /** Two or more plates of a Bambu Studio or Orca Slicer project; empty otherwise. */
  plates: Plate[]
}
export type MeshData = {
  center?: [number, number, number]
  positions: Float32Array<ArrayBuffer>
  /** The file's own colors: sRGB 0–1, three per vertex like positions; -1 where the file gives no color. */
  colors?: Float32Array<ArrayBuffer>
  dimensions: [number, number, number]
  radius: number
  /** The triangles in the file. */
  triangles: number
  /** Set when the preview was simplified: the triangles actually drawn. */
  simplifiedTo?: number
  unit: 'mm' | null
  threeMf?: ThreeMfInfo
}
export type MeshReply =
  | { type: 'parsing' }
  | { type: 'ready'; mesh: MeshData }
  | { type: 'failed'; message: string }

export function meshFormat(name: string): MeshFormat | undefined {
  const dot = name.lastIndexOf('.')
  if (dot === -1) return
  const suffix = name.slice(dot + 1).toLowerCase()
  if (suffix === 'step' || suffix === 'stp') return 'step'
  return suffix === 'stl' || suffix === 'obj' || suffix === '3mf' ? suffix : undefined
}

export function checkPreviewSize(sizeBytes: number) {
  if (!Number.isSafeInteger(sizeBytes) || sizeBytes < 1) throw new Error('This file is empty or has an invalid size.')
  if (sizeBytes > MAX_PREVIEW_BYTES) throw new Error(`This file exceeds the ${MAX_PREVIEW_BYTES / 1024 / 1024} MiB preview limit.`)
}

export const PARSER_VERSION = 1

export type ExtractionReport =
  | { status: 'SUCCEEDED'; parserVersion: number; dimensions: number[]; unit: 'mm' | null; triangles: number; objects: number | null }
  | { status: 'FAILED'; parserVersion: number; error: string }

export function extractionReport(result: MeshData | { error: string }): ExtractionReport {
  if ('error' in result) return { status: 'FAILED', parserVersion: PARSER_VERSION, error: result.error.slice(0, 200) }
  return {
    status: 'SUCCEEDED', parserVersion: PARSER_VERSION, dimensions: result.dimensions, unit: result.unit,
    triangles: result.triangles, objects: result.threeMf?.objects ?? null,
  }
}

export function canRenderMesh() {
  try {
    const context = document.createElement('canvas').getContext('webgl2')
    if (!context) return false
    context.getExtension('WEBGL_lose_context')?.loseContext()
    return true
  } catch {
    return false
  }
}
