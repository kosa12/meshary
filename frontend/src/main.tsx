import { useEffect, useState, type FormEvent } from 'react'
import { createRoot } from 'react-dom/client'
import { AccountSettings } from './AccountSettings'
import { AdminOverview } from './AdminOverview'
import { ModelLibrary } from './ModelLibrary'
import { api, write, type CurrentUser } from './authApi'
import './style.css'

type Screen = 'loading' | 'setup' | 'login' | 'signed-in' | 'offline'

function AuthApp() {
  const [screen, setScreen] = useState<Screen>('loading')
  const [user, setUser] = useState<CurrentUser | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function refresh() {
    try {
      const current = await fetch(`${api}/me`)
      if (current.ok) {
        setUser(await current.json() as CurrentUser)
        setScreen('signed-in')
        return
      }
      if (current.status !== 401) throw new Error()
      const setup = await fetch(`${api}/setup`)
      if (!setup.ok) throw new Error()
      const { required } = await setup.json() as { required: boolean }
      setUser(null)
      setScreen(required ? 'setup' : 'login')
    } catch {
      setScreen('offline')
    }
  }

  useEffect(() => { void refresh() }, [])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError('')
    setBusy(true)
    const form = event.currentTarget
    try {
      const response = await write('POST', screen === 'setup' ? '/setup' : '/auth/login', new FormData(form))
      if (response.ok || response.status === 409) {
        form.reset()
        await refresh()
      } else if (response.status === 429) {
        setError('Too many sign-in attempts. Try again in a minute.')
      } else if (response.status === 401) {
        setError('The username or password was incorrect.')
      } else if (response.status === 400 && screen === 'setup') {
        setError('Check the username and password requirements.')
      } else {
        setError('The request failed. Try again.')
      }
    } catch {
      setError('Could not contact Printory. Try again.')
    } finally {
      setBusy(false)
    }
  }

  async function signOut() {
    setBusy(true)
    setError('')
    try {
      const response = await write('POST', '/auth/logout')
      if (!response.ok) throw new Error()
      await refresh()
    } catch {
      setError('Could not sign out. Try again.')
    } finally {
      setBusy(false)
    }
  }

  const setup = screen === 'setup'
  return (
    <main>
      <h1>Printory</h1>
      <p>A self-hosted library for your 3D-printable models.</p>
      {screen === 'loading' && <p role="status">Checking your session…</p>}
      {screen === 'offline' && <p role="alert">Printory is unavailable. <button onClick={refresh}>Retry</button></p>}
      {(setup || screen === 'login') && (
        <form key={screen} onSubmit={submit}>
          <h2>{setup ? 'Create the administrator account' : 'Sign in'}</h2>
          <label>Username<input name="username" autoComplete="username" autoCapitalize="none" maxLength={32}
            aria-describedby={setup ? 'username-help' : undefined} required /></label>
          {setup && <small id="username-help">Use 3–32 ASCII letters, numbers, dots, underscores or hyphens, starting with a letter or number.</small>}
          <label>Password<input name="password" type="password" autoComplete={setup ? 'new-password' : 'current-password'}
            minLength={setup ? 12 : undefined} aria-describedby={setup ? 'password-help' : undefined} required /></label>
          {setup && <small id="password-help">Use at least 12 characters and at most 72 UTF-8 bytes.</small>}
          <button type="submit" disabled={busy}>{setup ? 'Create account' : 'Sign in'}</button>
        </form>
      )}
      {screen === 'signed-in' && user && (
        <>
          <p>Signed in as <strong>{user.username}</strong>.</p>
          <button onClick={signOut} disabled={busy}>Sign out</button>
          <ModelLibrary refreshSession={refresh} />
          <AccountSettings user={user} refreshSession={refresh} />
          {user.role === 'ADMIN' && <AdminOverview refreshSession={refresh} />}
        </>
      )}
      {error && <p role="alert">{error}</p>}
    </main>
  )
}

createRoot(document.getElementById('root')!).render(<AuthApp />)
