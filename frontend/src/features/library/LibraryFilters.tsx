import type { LabelRef } from '../labels'
import { noFilters, type Filters } from './filters'

export function LibraryFilters({ filters, search, active, loading, collections, tags, onSearchChange, onSearch, onApply }: {
  filters: Filters
  search: string
  active: boolean
  loading: boolean
  collections: LabelRef[]
  tags: LabelRef[]
  onSearchChange: (text: string) => void
  onSearch: () => void
  onApply: (next: Filters) => void
}) {
  return (
    <form role="search" onSubmit={(event) => { event.preventDefault(); onSearch() }}>
      <label>Search models<input type="search" value={search} maxLength={200} onChange={(event) => onSearchChange(event.target.value)} /></label>
      <button type="submit" disabled={loading}>Search</button>
      <label>Collection<select value={filters.collection} disabled={loading} onChange={(event) => onApply({ ...filters, collection: event.target.value })}>
        <option value="">Any</option>{collections.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
      </select></label>
      <label>Tag<select value={filters.tag} disabled={loading} onChange={(event) => onApply({ ...filters, tag: event.target.value })}>
        <option value="">Any</option>{tags.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
      </select></label>
      <label>Format<select value={filters.format} disabled={loading} onChange={(event) => onApply({ ...filters, format: event.target.value })}>
        <option value="">Any</option><option value="stl">STL</option><option value="obj">OBJ</option>
        <option value="3mf">3MF</option><option value="step">STEP</option>
      </select></label>
      <label className="check"><input type="checkbox" checked={filters.favorite} disabled={loading}
        onChange={(event) => onApply({ ...filters, favorite: event.target.checked })} /> Favorites only</label>
      <label>Sort by<select value={filters.sort} disabled={loading} onChange={(event) => onApply({ ...filters, sort: event.target.value })}>
        <option value="">{filters.q ? 'Best match' : 'Recently updated'}</option>
        <option value="created">Newest</option><option value="title">Title</option>
        {filters.q && <option value="updated">Recently updated</option>}
      </select></label>
      {active && <button type="button" disabled={loading} onClick={() => { onSearchChange(''); onApply(noFilters) }}>Clear search and filters</button>}
    </form>
  )
}
