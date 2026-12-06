import { Search, Star, X } from 'lucide-react'
import type { LabelRef } from '../labels'
import { noFilters, type Filters } from './filters'

export function LibraryFilters({ filters, search, active, loading, collections, tags, showCollection = true, onSearchChange, onSearch, onApply }: {
  filters: Filters
  search: string
  active: boolean
  loading: boolean
  collections: LabelRef[]
  tags: LabelRef[]
  /** False when collections are chosen in the sidebar instead. */
  showCollection?: boolean
  onSearchChange: (text: string) => void
  onSearch: () => void
  onApply: (next: Filters) => void
}) {
  return (
    <form role="search" className="filters" onSubmit={(event) => { event.preventDefault(); onSearch() }}>
      <div className="search-box">
        <Search size={18} aria-hidden="true" />
        <label className="visually-hidden" htmlFor="library-search">Search models</label>
        <input id="library-search" type="search" value={search} maxLength={200} placeholder="Search models"
          onChange={(event) => onSearchChange(event.target.value)} />
        {active && <button type="button" className="ghost search-clear" title="Clear search and filters" disabled={loading} onClick={() => { onSearchChange(''); onApply(noFilters) }}>
          <X size={14} aria-hidden="true" /><span className="visually-hidden">Clear search and filters</span></button>}
        <button type="submit" disabled={loading}>Search</button>
      </div>
      {showCollection && <label className="select"><span className="visually-hidden">Collection</span>
        <select value={filters.collection} disabled={loading} onChange={(event) => onApply({ ...filters, collection: event.target.value })}>
          <option value="">All collections</option>{collections.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
        </select></label>}
      <label className="select"><span className="visually-hidden">Tag</span>
        <select value={filters.tag} disabled={loading} onChange={(event) => onApply({ ...filters, tag: event.target.value })}>
          <option value="">All tags</option>{tags.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
        </select></label>
      <label className="select"><span className="visually-hidden">Format</span>
        <select value={filters.format} disabled={loading} onChange={(event) => onApply({ ...filters, format: event.target.value })}>
          <option value="">All formats</option><option value="stl">STL</option><option value="obj">OBJ</option>
          <option value="3mf">3MF</option><option value="step">STEP</option>
        </select></label>
      <label className="select"><span className="visually-hidden">Sort by</span>
        <select value={filters.sort} disabled={loading} onChange={(event) => onApply({ ...filters, sort: event.target.value })}>
          <option value="">{filters.q ? 'Best match' : 'Recently updated'}</option>
          <option value="created">Newest</option><option value="title">Title</option>
          {filters.q && <option value="updated">Recently updated</option>}
        </select></label>
      <label className="toggle"><input type="checkbox" checked={filters.favorite} disabled={loading}
        onChange={(event) => onApply({ ...filters, favorite: event.target.checked })} /><Star size={14} aria-hidden="true" />Favorites only</label>
    </form>
  )
}
