import type { LabelRef } from './types'

export function LabelChips({ collections, tags }: { collections: LabelRef[]; tags: LabelRef[] }) {
  if (collections.length === 0 && tags.length === 0) return null
  return (
    <div className="label-chips">
      {collections.length > 0 && <ul aria-label="Collections">{collections.map((item) => <li key={item.id}>{item.name}</li>)}</ul>}
      {tags.length > 0 && <ul aria-label="Tags">{tags.map((item) => <li key={item.id} className="tag">#{item.name}</li>)}</ul>}
    </div>
  )
}
