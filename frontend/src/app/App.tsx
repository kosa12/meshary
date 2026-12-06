import { AccountSettings } from '../features/accounts'
import { AdminOverview } from '../features/admin'
import { CredentialsForm, useSession } from '../features/auth'
import { ModelLibrary } from '../features/library'

export function AuthApp() {
  const { screen, user, busy, error, refresh, submit, signOut } = useSession()
  const setup = screen === 'setup'
  return (
    <main>
      <h1>Printory</h1>
      <p>A self-hosted library for your 3D-printable models.</p>
      {screen === 'loading' && <p role="status">Checking your session…</p>}
      {screen === 'offline' && <p role="alert">Printory is unavailable. <button onClick={refresh}>Retry</button></p>}
      {(setup || screen === 'login') && <CredentialsForm key={screen} setup={setup} busy={busy} onSubmit={submit} />}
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
