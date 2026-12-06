import { Toast } from '../components/Toast'
import { useState } from 'react'
import { DEFAULT_MESH_COLOR, MeshColorContext } from '../lib/meshColor'
import { Boxes, DatabaseBackup, HardDrive, Info, LogOut, Palette, Settings, SlidersHorizontal, UserRound, Users, type LucideIcon } from 'lucide-react'
import { AccountSettings } from '../features/accounts'
import { Logo } from '../components/Logo'
import { UploadSettings } from '../features/admin/UploadSettings'
import { Appearance } from '../features/appearance/Appearance'
import { About } from '../features/about/About'
import { AdminOverview, Backups } from '../features/admin'
import { CredentialsForm, useSession } from '../features/auth'
import { ModelLibrary } from '../features/library'
import { hadSession } from '../lib/sessionHint'

type View = 'library' | 'settings'

export function AuthApp() {
  const { screen, user, busy, error, clearError, refresh, submit, signOut } = useSession()
  const [view, setView] = useState<View>('library')
  const [collectionsSlot, setCollectionsSlot] = useState<HTMLElement | null>(null)
  const setup = screen === 'setup'
  if (screen === 'signed-in' && user) {
    const items: Array<{ id: View; label: string; Icon: LucideIcon }> = [
      { id: 'library', label: 'Library', Icon: Boxes },
    ]
    const sections: Array<{ id: string; label: string; Icon: LucideIcon }> = [
      { id: 'settings-account', label: 'Account', Icon: UserRound },
      { id: 'settings-users', label: 'Users', Icon: Users },
      { id: 'settings-appearance', label: 'Appearance', Icon: Palette },
      { id: 'settings-uploads', label: 'Uploads', Icon: SlidersHorizontal },
      { id: 'settings-storage', label: 'Storage', Icon: HardDrive },
      { id: 'settings-backups', label: 'Backups', Icon: DatabaseBackup },
      { id: 'settings-about', label: 'About', Icon: Info },
    ]
    // Panels stay mounted (hidden) so the library keeps its page, filters and open panels while you visit settings.
    return (
      <MeshColorContext.Provider value={user.meshColor ?? DEFAULT_MESH_COLOR}>
      <div className="shell">
        <aside className="sidebar">
          <h1 className="wordmark"><Logo />Meshary</h1>
          <nav aria-label="Main">
            {items.map(({ id, label, Icon }) => (
              <button key={id} type="button" className="nav-item" aria-current={view === id ? 'page' : undefined} onClick={() => setView(id)}>
                <Icon size={18} aria-hidden="true" />{label}
              </button>
            ))}
          </nav>
          <div className="sidebar-collections" ref={setCollectionsSlot} />
          <div className="whoami">
            <button type="button" className="nav-item" aria-current={view === 'settings' ? 'page' : undefined} onClick={() => setView('settings')}>
              <Settings size={18} aria-hidden="true" />Settings
            </button>
            <span>Signed in as <strong>{user.username}</strong>.</span>
            <button type="button" className="nav-item" onClick={signOut} disabled={busy}><LogOut size={18} aria-hidden="true" />Sign out</button>
          </div>
        </aside>
        <main className="page">
          <div hidden={view !== 'library'}><ModelLibrary refreshSession={refresh} collectionsSlot={collectionsSlot} showLibrary={() => setView('library')} /></div>
          <div className="settings" hidden={view !== 'settings'}>
            <header className="settings-header">
              <h2 className="page-title">Settings</h2>
              <p>{user.role === 'ADMIN' ? 'Your account, the people who use this Meshary and its storage.' : 'Your account and password.'}</p>
            </header>
            {user.role === 'ADMIN' && (
              <nav className="settings-nav" aria-label="Settings sections">
                {sections.map(({ id, label, Icon }) => (
                  <a key={id} href={`#${id}`} className="nav-item" onClick={(event) => {
                    event.preventDefault()
                    document.getElementById(id)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
                  }}><Icon size={18} aria-hidden="true" />{label}</a>
                ))}
              </nav>
            )}
            <div className="settings-body">
              <AccountSettings user={user} refreshSession={refresh} />
              <Appearance user={user} refreshSession={refresh} />
              {user.role === 'ADMIN' && <UploadSettings refreshSession={refresh} />}
              {user.role === 'ADMIN' && <AdminOverview refreshSession={refresh} />}
              {user.role === 'ADMIN' && <Backups refreshSession={refresh} />}
              <About />
            </div>
          </div>
        </main>
        {error && <Toast tone="error" onClose={clearError}>{error}</Toast>}
      </div>
      </MeshColorContext.Provider>
    )
  }
  if (screen === 'loading') {
    // Draw the app frame at once when this browser was signed in, so the page does not jump from a login card to the app.
    const checking = <p role="status" className="visually-hidden">Checking your session…</p>
    return hadSession()
      ? <div className="shell" aria-busy="true"><aside className="sidebar"><h1 className="wordmark"><Logo />Meshary</h1></aside><main className="page">{checking}</main></div>
      : checking
  }
  return (
    <main className="auth">
      <h1 className="wordmark"><Logo />Meshary</h1>
      <p className="tagline">A self-hosted library for your 3D-printable models.</p>
      {screen === 'offline' && <p role="alert">Meshary is unavailable. <button onClick={refresh}>Retry</button></p>}
      {(setup || screen === 'login') && <CredentialsForm key={screen} setup={setup} busy={busy} onSubmit={submit} />}
      {error && <p role="alert">{error}</p>}
    </main>
  )
}
