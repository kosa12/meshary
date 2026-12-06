import { Folder, Library, Settings2 } from 'lucide-react'
import type { LabelSummary } from '../labels'

/** The sidebar's collection list: one click filters the library to a collection. */
export function CollectionNav({ collections, selected, onSelect, onManage }: {
  collections: LabelSummary[]
  selected: string
  onSelect: (id: string) => void
  onManage: () => void
}) {
  return (
    <nav className="collection-nav" aria-label="Collections">
      <div className="collection-head">
        <h2>Collections</h2>
        <button type="button" className="icon-button" aria-label="Manage collections and tags" title="Manage collections and tags" onClick={onManage}>
          <Settings2 size={16} aria-hidden="true" />
        </button>
      </div>
      <button type="button" className="nav-item" aria-current={selected === '' ? 'true' : undefined} onClick={() => onSelect('')}>
        <Library size={16} aria-hidden="true" />All models
      </button>
      {collections.map((collection) => (
        <button key={collection.id} type="button" className="nav-item" aria-current={selected === collection.id ? 'true' : undefined}
          onClick={() => onSelect(collection.id)}>
          <Folder size={16} aria-hidden="true" /><span className="nav-label">{collection.name}</span><span className="nav-count">{collection.modelCount}</span>
        </button>
      ))}
      {collections.length === 0 && <p className="nav-empty">No collections yet.</p>}
    </nav>
  )
}
