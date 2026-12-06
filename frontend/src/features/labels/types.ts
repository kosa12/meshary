export type LabelKind = 'collections' | 'tags'
export type LabelRef = { id: string; name: string }
export type LabelSummary = LabelRef & { modelCount: number }

export const kindTitles = { collections: 'Collections', tags: 'Tags' } as const
export const kindNames = { collections: 'collection', tags: 'tag' } as const
