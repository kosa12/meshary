const KEY = 'meshary-signed-in'

/** Whether this browser was signed in last time; only a layout hint, the server still decides. */
export function hadSession(): boolean {
  try {
    return localStorage.getItem(KEY) === '1'
  } catch {
    return false
  }
}

export function rememberSession(signedIn: boolean) {
  try {
    if (signedIn) localStorage.setItem(KEY, '1')
    else localStorage.removeItem(KEY)
  } catch {
    // Private mode or blocked storage: the page just shows no placeholder while it checks.
  }
}
