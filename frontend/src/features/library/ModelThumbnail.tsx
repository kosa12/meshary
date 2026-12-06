import { useState } from 'react'
import { Box } from 'lucide-react'
import { api } from '../../api/client'
import type { LibraryModel } from './types'

export function ModelThumbnail({ model }: { model: LibraryModel }) {
  const [failedVersion, setFailedVersion] = useState<number | null>(null)
  const version = model.thumbnailUpdatedAt
  if (version === null || version === failedVersion) {
    return <span className="model-thumbnail placeholder"><Box size={28} aria-hidden="true" />No thumbnail</span>
  }
  return <img className="model-thumbnail" alt="" width={320} height={200} loading="lazy"
    src={`${api}/models/${model.id}/thumbnail?v=${version}`} onError={() => setFailedVersion(version)} />
}
