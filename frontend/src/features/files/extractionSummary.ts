import type { FileMetadata } from './types'

export function extractionSummary(metadata: FileMetadata | null) {
  if (!metadata) return 'Not extracted yet. Open the preview or use Extract details.'
  if (metadata.status === 'FAILED') return `Extraction failed: ${metadata.error}`
  const [x, y, z] = metadata.dimensions ?? []
  const size = [x, y, z].map((value) => value.toLocaleString(undefined, { maximumSignificantDigits: 5 })).join(' × ')
  const objects = metadata.objects === null ? '' : `, ${metadata.objects} objects`
  return `${size} ${metadata.unit ?? 'file units'}, ${metadata.triangles?.toLocaleString()} triangles${objects}. Measured by your browser and advisory only.`
}
