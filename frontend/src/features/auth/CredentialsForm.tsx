import type { FormEvent } from 'react'

export function CredentialsForm({ setup, busy, onSubmit }: { setup: boolean; busy: boolean; onSubmit: (event: FormEvent<HTMLFormElement>) => void }) {
  return (
    <form onSubmit={onSubmit}>
      <h2>{setup ? 'Create the administrator account' : 'Sign in'}</h2>
      <label>Username<input name="username" autoComplete="username" autoCapitalize="none" maxLength={32}
        aria-describedby={setup ? 'username-help' : undefined} required /></label>
      {setup && <small id="username-help">Use 3–32 ASCII letters, numbers, dots, underscores or hyphens, starting with a letter or number.</small>}
      <label>Password<input name="password" type="password" autoComplete={setup ? 'new-password' : 'current-password'}
        minLength={setup ? 12 : undefined} aria-describedby={setup ? 'password-help' : undefined} required /></label>
      {setup && <small id="password-help">Use at least 12 characters and at most 72 UTF-8 bytes.</small>}
      <button type="submit" disabled={busy}>{setup ? 'Create account' : 'Sign in'}</button>
    </form>
  )
}
