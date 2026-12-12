import { useEffect, useRef, useState, type FormEvent } from 'react'
import { api, write } from '../../api/client'
import { rememberSession } from '../../lib/sessionHint'
import { clearMeshCache } from '../viewer/meshCache'
import type { CurrentUser } from './types'

const LEGACY_CACHE = 'meshary-legacy-downloads-cleared'

export type Screen = 'loading' | 'setup' | 'login' | 'signed-in' | 'offline'

/** Owns the browser's view of the server session: who is signed in, first-run setup, sign-in and sign-out. */
export function useSession() {
  const [screen, setScreen] = useState<Screen>('loading')
  const [user, setUser] = useState<CurrentUser | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const pending = useRef<AbortController | null>(null)

  async function refresh() {
    pending.current?.abort()
    const controller = new AbortController()
    pending.current = controller
    const { signal } = controller
    try {
      const current = await fetch(`${api}/me`, { signal })
      if (current.ok) {
        const profile = await current.json() as CurrentUser
        if (signal.aborted) return
        setUser(profile)
        rememberSession(true)
        setScreen('signed-in')
        return
      }
      if (current.status !== 401) throw new Error()
      if (signal.aborted) return
      clearMeshCache()
      rememberSession(false)
      const setup = await fetch(`${api}/setup`, { signal })
      if (!setup.ok) throw new Error()
      const { required } = await setup.json() as { required: boolean }
      if (signal.aborted) return
      setUser(null)
      setScreen(required ? 'setup' : 'login')
    } catch {
      if (!signal.aborted) setScreen('offline')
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
      setError('Could not contact Meshary. Try again.')
    } finally {
      setBusy(false)
    }
  }

  async function signOut() {
    setBusy(true)
    setError('')
    try {
      const fields = new FormData()
      try {
        if (localStorage.getItem(LEGACY_CACHE) === '1') fields.set('legacyCacheCleared', '1')
      } catch {
        // With storage blocked, keep requesting the legacy cleanup.
      }
      const response = await write('POST', '/auth/logout', fields)
      if (response.status !== 204) throw new Error()
      pending.current?.abort()
      rememberSession(false)
      clearMeshCache()
      setUser(null)
      setScreen('login')
      if (response.headers.get('Clear-Site-Data') === '"cache"') {
        try {
          localStorage.setItem(LEGACY_CACHE, '1')
        } catch {
          // A missing marker only repeats the cleanup.
        }
      }
    } catch {
      setError('Could not sign out. Try again.')
    } finally {
      setBusy(false)
    }
  }

  return { screen, user, busy, error, clearError: () => setError(''), refresh, submit, signOut }
}
