import { Dialog } from '../../components/Dialog'
import { Toast } from '../../components/Toast'
import { useEffect, useState, type FormEvent } from 'react'
import { ChevronRight, KeyRound, Palette, Pencil, UserPlus } from 'lucide-react'
import { useTheme, type Theme } from '../../lib/theme'
import { api, requireSuccess, write } from '../../api/client'
import type { CurrentUser } from '../auth/types'
import { formatBytes } from '../admin/formatBytes'

type Account = CurrentUser & { enabled: boolean; usedBytes?: number; quotaBytes?: number | null }
type Storage = { usedBytes: number; quotaBytes: number | null }
const GIB = 1024 ** 3
const THEMES: { value: Theme; label: string }[] = [
  { value: 'system', label: 'Same as device' }, { value: 'light', label: 'Light' }, { value: 'dark', label: 'Dark' },
]
const usage = (used: number, quota: number | null | undefined) =>
  quota == null ? `${formatBytes(used)} used` : `${formatBytes(used)} of ${formatBytes(quota)}`
type Props = { user: CurrentUser; refreshSession: () => Promise<void> }

export function AccountSettings({ user, refreshSession }: Props) {
  const [accounts, setAccounts] = useState<Account[] | null>(null)
  const [loadError, setLoadError] = useState('')
  const [feedback, setFeedback] = useState<{ message: string; error: boolean } | null>(null)
  const [busy, setBusy] = useState(false)
  const [storage, setStorage] = useState<Storage | null>(null)
  const [panel, setPanel] = useState<'password' | 'create' | 'appearance' | Account | null>(null)
  const [theme, setTheme] = useTheme()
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
  useEffect(() => {
    fetch(`${api}/me/storage`).then((response) => response.ok ? response.json() as Promise<Storage> : null).then(setStorage, () => setStorage(null))
  }, [accounts])

  function submit(path: string, success: string, passwordField: string, transform?: (fields: FormData) => void) {
    return async (event: FormEvent<HTMLFormElement>) => {
      event.preventDefault()
      setBusy(true)
      setFeedback(null)
      const form = event.currentTarget
      try {
        const fields = new FormData(form)
        const confirmation = fields.get('confirm')
        fields.delete('confirm')
        if (confirmation !== null && confirmation !== fields.get(passwordField)) {
          setFeedback({ message: 'The two passwords do not match.', error: true })
          return
        }
        transform?.(fields)
        const response = await write('POST', path, fields)
        if (response.status === 401 && path !== '/me/password') {
          await refreshSession()
          return
        }
        await requireSuccess(response)
        form.reset()
        setPanel(null)
        setFeedback({ message: success, error: false })
        if (path === '/me/password') await refreshSession()
        else {
          await loadAccounts()
          if (path.endsWith('/username')) await refreshSession()
        }
      } catch (failure) {
        setFeedback({ message: failure instanceof Error ? failure.message : 'The request failed.', error: true })
      } finally {
        setBusy(false)
      }
    }
  }

  return (
    <>
      <section aria-labelledby="profile-title" className="settings-section" id="settings-account">
        <header className="settings-section-head">
          <h2 id="profile-title">Your account</h2>
          <p>Your role and sign-in password.</p>
        </header>
        <div className="settings-panel">
          <p className="settings-row settings-role"><span>Role</span><strong>{admin ? 'Administrator' : 'User'}</strong></p>
          {storage && <p className="settings-row"><span>Storage</span><strong>{usage(storage.usedBytes, storage.quotaBytes)}</strong></p>}
          <button type="button" className="settings-action" onClick={() => setPanel('appearance')}>
            <Palette size={16} aria-hidden="true" />Appearance<small>{THEMES.find((option) => option.value === theme)?.label}</small><ChevronRight size={16} aria-hidden="true" className="chevron" />
          </button>
          <button type="button" className="settings-action" onClick={() => setPanel('password')}>
            <KeyRound size={16} aria-hidden="true" />Change password<ChevronRight size={16} aria-hidden="true" className="chevron" />
          </button>
        </div>
      </section>
      {admin && (
        <section aria-labelledby="accounts-title" className="settings-section" id="settings-users">
          <header className="settings-section-head">
            <h2 id="accounts-title">Manage accounts</h2>
            <p>Everyone who can sign in to this Meshary. Each person sees only their own library.</p>
          </header>
          {loadError && <p role="alert">{loadError} <button type="button" onClick={loadAccounts}>Retry</button></p>}
          {accounts === null && !loadError && <p role="status">Loading accounts…</p>}
          <div className="settings-panel">
            <button type="button" className="settings-action" onClick={() => setPanel('create')}>
              <UserPlus size={16} aria-hidden="true" />Create account<ChevronRight size={16} aria-hidden="true" className="chevron" />
            </button>
            {accounts?.map((account) => (
              <article key={account.id} className="account">
                <span className="avatar" aria-hidden="true">{account.username.charAt(0).toUpperCase()}</span>
                <div className="account-head">
                  <h3>{account.username}{account.id === user.id ? ' (you)' : ''}</h3>
                  {account.usedBytes !== undefined && <small>{usage(account.usedBytes, account.quotaBytes)}</small>}
                  <p className="account-badges">
                    <span className="badge">{account.role === 'ADMIN' ? 'Administrator' : 'User'}</span>
                    <span className={account.enabled ? 'badge' : 'badge off'}>{account.enabled ? 'Enabled' : 'Disabled'}</span>
                  </p>
                </div>
                <div className="account-actions">
                  <button type="button" className="ghost" aria-label={`Edit ${account.username}`} onClick={() => setPanel(account)}>
                    <Pencil size={14} aria-hidden="true" />Edit
                  </button>
                  {account.id !== user.id && (
                    <form onSubmit={submit(`/admin/accounts/${account.id}/enabled`, account.enabled ? 'Account disabled.' : 'Account enabled.', 'enabled')}>
                      <input type="hidden" name="enabled" value={String(!account.enabled)} />
                      <button disabled={busy} className={account.enabled ? 'danger-outline' : undefined}>{account.enabled ? 'Disable account' : 'Enable account'}</button>
                    </form>
                  )}
                </div>
              </article>
            ))}
          </div>
        </section>
      )}
      {panel === 'appearance' && (
        <Dialog side title="Appearance" onClose={() => setPanel(null)}>
          <fieldset>
            <legend>Theme</legend>
            {THEMES.map(({ value, label }) => (
              <label key={value} className="check"><input type="radio" name="theme" checked={theme === value} onChange={() => setTheme(value)} />{label}</label>
            ))}
          </fieldset>
          <p className="settings-hint">Applies at once and is remembered in this browser only.</p>
        </Dialog>
      )}
      {panel === 'password' && (
        <Dialog side title="Change password" onClose={() => setPanel(null)}>
          <form onSubmit={submit('/me/password', 'Password changed.', 'newPassword')}>
            <label>Current password<input name="currentPassword" type="password" autoComplete="current-password" required /></label>
            <label>New password<input name="newPassword" type="password" autoComplete="new-password" minLength={12} required /></label>
            <label>Confirm new password<input name="confirm" type="password" autoComplete="new-password" minLength={12} required /></label>
            <p className="settings-hint">Use at least 12 characters. You stay signed in on this device.</p>
            <button disabled={busy}>Change password</button>
          </form>
        </Dialog>
      )}
      {panel === 'create' && (
        <Dialog side title="Create account" onClose={() => setPanel(null)}>
          <form onSubmit={submit('/admin/accounts', 'Account created.', 'password')}>
            <label>Username<input name="username" autoCapitalize="none" autoComplete="off" maxLength={32} required /></label>
            <label>Password<input name="password" type="password" autoComplete="new-password" minLength={12} required /></label>
            <label>Confirm password<input name="confirm" type="password" autoComplete="new-password" minLength={12} required /></label>
            <label>Role<select name="role" defaultValue="USER"><option value="USER">User</option><option value="ADMIN">Administrator</option></select></label>
            <button disabled={busy}>Create account</button>
          </form>
        </Dialog>
      )}
      {panel !== null && typeof panel === 'object' && (
        <Dialog side title={`Edit ${panel.username}`} onClose={() => setPanel(null)}>
          <form onSubmit={submit(`/admin/accounts/${panel.id}/username`, 'Username changed.', 'username')}>
            <label>Username<input name="username" defaultValue={panel.username} autoCapitalize="none" autoComplete="off" maxLength={32} required /></label>
            <button disabled={busy}>Save username</button>
          </form>
          <hr />
          <form onSubmit={submit(`/admin/accounts/${panel.id}/quota`, 'Storage quota saved.', 'quotaBytes', (fields) => {
            const gib = String(fields.get('quota') ?? '').trim()
            fields.delete('quota')
            fields.set('quotaBytes', gib === '' ? '' : String(Math.round(Number(gib) * GIB)))
          })}>
            <label>Storage quota (GiB)<input name="quota" type="number" min="0" step="any" placeholder="No limit"
              defaultValue={panel.quotaBytes == null ? '' : panel.quotaBytes / GIB} /></label>
            <p className="settings-hint">{usage(panel.usedBytes ?? 0, panel.quotaBytes)}. Leave empty for no limit. Lowering the quota never removes files; it only blocks new uploads.</p>
            <button disabled={busy}>Save quota</button>
          </form>
          <hr />
          {panel.id === user.id ? (
            <form onSubmit={submit('/me/password', 'Password changed.', 'newPassword')}>
              <label>Current password<input name="currentPassword" type="password" autoComplete="current-password" required /></label>
              <label>New password<input name="newPassword" type="password" autoComplete="new-password" minLength={12} required /></label>
              <label>Confirm new password<input name="confirm" type="password" autoComplete="new-password" minLength={12} required /></label>
              <button disabled={busy}>Change password</button>
            </form>
          ) : (
            <form onSubmit={submit(`/admin/accounts/${panel.id}/password`, 'Password reset.', 'password')}>
              <label>New password<input name="password" type="password" autoComplete="new-password" minLength={12} required /></label>
              <label>Confirm new password<input name="confirm" type="password" autoComplete="new-password" minLength={12} required /></label>
              <button disabled={busy}>Reset password</button>
            </form>
          )}
        </Dialog>
      )}
      {feedback && <Toast tone={feedback.error ? 'error' : 'success'} onClose={() => setFeedback(null)}>{feedback.message}</Toast>}
    </>
  )
}
