import { useEffect, useState, type FormEvent } from 'react'
import { api, requireSuccess, write } from '../../api/client'
import type { CurrentUser } from '../auth/types'

type Account = CurrentUser & { enabled: boolean }
type Props = { user: CurrentUser; refreshSession: () => Promise<void> }

export function AccountSettings({ user, refreshSession }: Props) {
  const [accounts, setAccounts] = useState<Account[] | null>(null)
  const [loadError, setLoadError] = useState('')
  const [feedback, setFeedback] = useState<{ message: string; error: boolean } | null>(null)
  const [busy, setBusy] = useState(false)
  const admin = user.role === 'ADMIN'

  async function loadAccounts() {
    setLoadError('')
    try {
      const response = await fetch(`${api}/admin/accounts`)
      if (response.status === 401) return refreshSession()
      await requireSuccess(response)
      setAccounts(await response.json() as Account[])
    } catch (failure) {
      setLoadError(failure instanceof Error ? failure.message : 'Could not load accounts.')
    }
  }

  useEffect(() => { if (admin) void loadAccounts() }, [admin])

  function submit(path: string, success: string) {
    return async (event: FormEvent<HTMLFormElement>) => {
      event.preventDefault()
      setBusy(true)
      setFeedback(null)
      const form = event.currentTarget
      try {
        const response = await write('POST', path, new FormData(form))
        if (response.status === 401 && path !== '/me/password') {
          await refreshSession()
          return
        }
        await requireSuccess(response)
        form.reset()
        setFeedback({ message: success, error: false })
        if (path === '/me/password') await refreshSession()
        else await loadAccounts()
      } catch (failure) {
        setFeedback({ message: failure instanceof Error ? failure.message : 'The request failed.', error: true })
      } finally {
        setBusy(false)
      }
    }
  }

  return (
    <>
      <section aria-labelledby="profile-title">
        <h2 id="profile-title">Your account</h2>
        <p>Role: {admin ? 'Administrator' : 'User'}</p>
        <details>
          <summary>Change password</summary>
          <form onSubmit={submit('/me/password', 'Password changed.')}>
            <label>Current password<input name="currentPassword" type="password" autoComplete="current-password" required /></label>
            <label>New password<input name="newPassword" type="password" autoComplete="new-password" minLength={12} required /></label>
            <button disabled={busy}>Change password</button>
          </form>
        </details>
      </section>
      {admin && (
        <section aria-labelledby="accounts-title">
          <h2 id="accounts-title">Manage accounts</h2>
          <details>
            <summary>Create account</summary>
            <form onSubmit={submit('/admin/accounts', 'Account created.')}>
              <label>Username<input name="username" autoCapitalize="none" autoComplete="off" maxLength={32} required /></label>
              <label>Password<input name="password" type="password" autoComplete="new-password" minLength={12} required /></label>
              <label>Role<select name="role" defaultValue="USER"><option value="USER">User</option><option value="ADMIN">Administrator</option></select></label>
              <button disabled={busy}>Create account</button>
            </form>
          </details>
          {loadError && <p role="alert">{loadError} <button type="button" onClick={loadAccounts}>Retry</button></p>}
          {accounts === null && !loadError && <p role="status">Loading accounts…</p>}
          {accounts?.map((account) => (
            <article key={account.id} className="account">
              <h3>{account.username}{account.id === user.id ? ' (you)' : ''}</h3>
              <p>{account.role === 'ADMIN' ? 'Administrator' : 'User'} · {account.enabled ? 'Enabled' : 'Disabled'}</p>
              {account.id !== user.id && (
                <>
                  <form onSubmit={submit(`/admin/accounts/${account.id}/enabled`, account.enabled ? 'Account disabled.' : 'Account enabled.')}>
                    <input type="hidden" name="enabled" value={String(!account.enabled)} />
                    <button disabled={busy}>{account.enabled ? 'Disable account' : 'Enable account'}</button>
                  </form>
                  <details>
                    <summary>Reset password</summary>
                    <form onSubmit={submit(`/admin/accounts/${account.id}/password`, 'Password reset.')}>
                      <label>New password<input name="password" type="password" autoComplete="new-password" minLength={12} required /></label>
                      <button disabled={busy}>Reset password</button>
                    </form>
                  </details>
                </>
              )}
            </article>
          ))}
        </section>
      )}
      {feedback && <p role={feedback.error ? 'alert' : 'status'}>{feedback.message}</p>}
    </>
  )
}
