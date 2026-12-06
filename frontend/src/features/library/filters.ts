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
