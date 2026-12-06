export const MAX_PREVIEW_BYTES = 16 * 1024 * 1024
export const MAX_TRIANGLES = 250_000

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
export type ThreeMfInfo = {
  application: string | null
  title: string | null
  designer: string | null
  license: string | null
  objects: number
  slicer: SlicerInfo | null
  thumbnail: Uint8Array<ArrayBuffer> | null
}
export type MeshData = {
  positions: Float32Array<ArrayBuffer>
  dimensions: [number, number, number]
  radius: number
  triangles: number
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
  if (sizeBytes > MAX_PREVIEW_BYTES) throw new Error('This file exceeds the 16 MiB preview limit.')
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
