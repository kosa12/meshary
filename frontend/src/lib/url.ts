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

/** The current address with some query parameters changed and the rest kept; an empty or null value removes one. */
export function hrefWith(change: Record<string, string | null>) {
  const params = new URLSearchParams(window.location.search)
  for (const [key, value] of Object.entries(change)) {
    if (value) params.set(key, value)
    else params.delete(key)
  }
  const query = params.toString()
  return `${window.location.pathname}${query ? `?${query}` : ''}${window.location.hash}`
}

/** True for a plain left click; with Ctrl, Cmd, Shift or Alt the browser opens the link in a new tab or window instead. */
export const plainClick = (event: { ctrlKey: boolean; metaKey: boolean; shiftKey: boolean; altKey: boolean }) =>
  !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey

/** Changes the address like hrefWith, pushing a history entry so Back returns to the previous state unless replace is set. */
export function setUrl(change: Record<string, string | null>, replace = false) {
  const next = hrefWith(change)
  if (next === `${window.location.pathname}${window.location.search}${window.location.hash}`) return
  if (replace) window.history.replaceState(null, '', next)
  else window.history.pushState(null, '', next)
  window.dispatchEvent(new Event(CHANGED))
}
