import type { LabelRef } from '../labels'

export type LibraryModel = {
  id: string
  title: string
  description: string | null
  author: string | null
  sourceUrl: string | null
  license: string | null
  updatedAt: number
  draftId: string | null
  draftBaseId?: string | null
  thumbnailUpdatedAt: number | null
  collections: LabelRef[]
  tags: LabelRef[]
  favorite: boolean
  revision: number | null
}

export type ModelPage = { items: LibraryModel[]; hasMore: boolean }
