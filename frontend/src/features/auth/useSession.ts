import { useEffect, useState, type FormEvent } from 'react'
import { api, write } from '../../api/client'
import { rememberSession } from '../../lib/sessionHint'
import type { CurrentUser } from './types'

export type Screen = 'loading' | 'setup' | 'login' | 'signed-in' | 'offline'

/** Owns the browser's view of the server session: who is signed in, first-run setup, sign-in and sign-out. */
export function useSession() {
  const [screen, setScreen] = useState<Screen>('loading')
  const [user, setUser] = useState<CurrentUser | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function refresh() {
    try {
      const current = await fetch(`${api}/me`)
      if (current.ok) {
        setUser(await current.json() as CurrentUser)
        rememberSession(true)
        setScreen('signed-in')
        return
      }
      if (current.status !== 401) throw new Error()
      rememberSession(false)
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
      setError('Could not contact Meshary. Try again.')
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

  return { screen, user, busy, error, clearError: () => setError(''), refresh, submit, signOut }
}
