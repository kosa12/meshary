export type Filters = { q: string; collection: string; tag: string; format: string; favorite: boolean; sort: string }

export const noFilters: Filters = { q: '', collection: '', tag: '', format: '', favorite: false, sort: '' }

/** Query string for the list endpoint; unset filters are left out. */
export function queryString(filters: Filters) {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(filters)) {
    if (value) params.set(key, String(value))
  }
  return params.toString()
}

/** The filters as the address holds them: the same names as the list endpoint, favorites as "true". */
export function filtersFrom(params: URLSearchParams): Filters {
  const get = (key: string) => params.get(key) ?? ''
  return { q: get('q'), collection: get('collection'), tag: get('tag'), format: get('format'), favorite: get('favorite') === 'true', sort: get('sort') }
}

export const filterParams = (filters: Filters) => ({ ...filters, favorite: filters.favorite ? 'true' : null })
