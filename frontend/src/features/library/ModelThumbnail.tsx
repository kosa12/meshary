import { useState } from 'react'
import { api } from '../../api/client'
import type { LibraryModel } from './types'

export function ModelThumbnail({ model }: { model: LibraryModel }) {
  const [failedVersion, setFailedVersion] = useState<number | null>(null)
  const version = model.thumbnailUpdatedAt
  if (version === null || version === failedVersion) {
    return <span className="model-thumbnail placeholder">No thumbnail</span>
  }
  return <img className="model-thumbnail" alt="" width={96} height={96} loading="lazy"
    src={`${api}/models/${model.id}/thumbnail?v=${version}`} onError={() => setFailedVersion(version)} />
}
