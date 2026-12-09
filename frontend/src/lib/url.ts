import { useMemo, useSyncExternalStore } from 'react'

// pushState fires no event of its own; this one tells the components reading the address that it changed.
const CHANGED = 'meshary:url'

function subscribe(notify: () => void) {
  window.addEventListener('popstate', notify)
  window.addEventListener(CHANGED, notify)
  return () => {
    window.removeEventListener('popstate', notify)
    window.removeEventListener(CHANGED, notify)
  }
}

/** The query string of the address: the screen, the library's filters and page, and the open model. */
export function useUrl() {
  const search = useSyncExternalStore(subscribe, () => window.location.search)
  return useMemo(() => new URLSearchParams(search), [search])
}

/**
 * Changes some query parameters and keeps the rest; an empty or null value removes one.
 * Pushes a history entry so Back returns to the previous state, unless replace is set.
 */
export function setUrl(change: Record<string, string | null>, replace = false) {
  const params = new URLSearchParams(window.location.search)
  for (const [key, value] of Object.entries(change)) {
    if (value) params.set(key, value)
    else params.delete(key)
  }
  const query = params.toString()
  const next = `${window.location.pathname}${query ? `?${query}` : ''}${window.location.hash}`
  if (next === `${window.location.pathname}${window.location.search}${window.location.hash}`) return
  if (replace) window.history.replaceState(null, '', next)
  else window.history.pushState(null, '', next)
  window.dispatchEvent(new Event(CHANGED))
}
