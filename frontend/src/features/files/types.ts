export const fileKinds = { MESH: 'Mesh', CAD: 'CAD', PROJECT: 'Slicer project', DOCUMENT: 'Document', IMAGE: 'Image' }
export type FileMetadata = {
  status: 'SUCCEEDED' | 'FAILED'
  dimensions: number[] | null
  unit: string | null
  triangles: number | null
  objects: number | null
  error: string | null
  updatedAt: number
}
export type DraftFile = {
  id: string
  path: string
  sizeBytes: number
  kind: keyof typeof fileKinds
  createdAt: number
  format: string
  sha256: string
  metadata: FileMetadata | null
}
export type PendingFile = { replaces?: string; id: string; file: File; path: string }
export type UploadItem = PendingFile & {
  status: 'waiting' | 'sending' | 'complete' | 'failed' | 'cancelled'
  percent: number | null
  detail?: string
}
