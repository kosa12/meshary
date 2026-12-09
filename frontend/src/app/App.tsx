import { Toast } from '../components/Toast'
import { useEffect, useRef, useState } from 'react'
import { DEFAULT_MESH_COLOR, MeshColorContext } from '../lib/meshColor'
import { Boxes, DatabaseBackup, HardDrive, Info, LogOut, Menu, Palette, Settings, X, SlidersHorizontal, UserRound, Users, type LucideIcon } from 'lucide-react'
import { AccountSettings } from '../features/accounts'
import { Logo } from '../components/Logo'
import { UploadSettings } from '../features/admin/UploadSettings'
import { Appearance } from '../features/appearance/Appearance'
import { About } from '../features/about/About'
import { AdminOverview, Backups } from '../features/admin'
import { CredentialsForm, useSession } from '../features/auth'
import { ModelLibrary } from '../features/library'
import { hadSession } from '../lib/sessionHint'
import { setUrl, useUrl } from '../lib/url'

type View = 'library' | 'settings'

export function AuthApp() {
  const { screen, user, busy, error, clearError, refresh, submit, signOut } = useSession()
  // The screen and settings section live in the address (?view=settings&section=backups), so refresh, Back and links keep them.
  const params = useUrl()
  const view: View = params.get('view') === 'settings' ? 'settings' : 'library'
  const section = view === 'settings' ? params.get('section') : null
  const [collectionsSlot, setCollectionsSlot] = useState<HTMLElement | null>(null)
  // The phone layout folds the sidebar into a menu behind a button; on wider screens the menu is always shown.
  const [menuOpen, setMenuOpen] = useState(false)
  const menuClose = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    if (!menuOpen) return
    menuClose.current?.focus()
    const close = (event: KeyboardEvent) => { if (event.key === 'Escape') setMenuOpen(false) }
    // The page behind the open menu is inert; widening past the phone layout must not leave it that way.
    const wide = window.matchMedia?.('(min-width: 52.0625rem)')
    const resized = () => { if (wide?.matches) setMenuOpen(false) }
    document.addEventListener('keydown', close)
    wide?.addEventListener('change', resized)
    return () => {
      document.removeEventListener('keydown', close)
      wide?.removeEventListener('change', resized)
    }
  }, [menuOpen])
  // The collection list is rendered into the sidebar by the library (a portal), so its clicks are caught on the DOM element.
  useEffect(() => {
    if (!collectionsSlot) return
    const close = (event: MouseEvent) => { if ((event.target as Element).closest('button')) setMenuOpen(false) }
    collectionsSlot.addEventListener('click', close)
    return () => collectionsSlot.removeEventListener('click', close)
  }, [collectionsSlot])
  // The settings page is shown on the next paint; scroll after it is visible. A section the account cannot see leaves the page at its top.
  const scrollTo = (id: string) => requestAnimationFrame(() => document.getElementById(`settings-${id}`)?.scrollIntoView({ behavior: 'smooth', block: 'start' }))
  useEffect(() => { if (section && screen === 'signed-in') scrollTo(section) }, [section, screen])
  const go = (next: View) => { setUrl({ view: next === 'settings' ? 'settings' : null, section: null }); setMenuOpen(false) }
  const goToSection = (id: string) => {
    setUrl({ view: 'settings', section: id })
    setMenuOpen(false)
    // Choosing the section already in the address changes nothing there, so scroll here as well.
    scrollTo(id)
  }
  const setup = screen === 'setup'
  if (screen === 'signed-in' && user) {
    const items: Array<{ id: View; label: string; Icon: LucideIcon }> = [
      { id: 'library', label: 'Library', Icon: Boxes },
    ]
    const sections: Array<{ id: string; label: string; Icon: LucideIcon }> = [
      { id: 'account', label: 'Account', Icon: UserRound },
      { id: 'users', label: 'Users', Icon: Users },
      { id: 'appearance', label: 'Appearance', Icon: Palette },
      { id: 'uploads', label: 'Uploads', Icon: SlidersHorizontal },
      { id: 'storage', label: 'Storage', Icon: HardDrive },
      { id: 'backups', label: 'Backups', Icon: DatabaseBackup },
      { id: 'about', label: 'About', Icon: Info },
    ]
    // Panels stay mounted (hidden) so the library keeps its page, filters and open panels while you visit settings.
    return (
      <MeshColorContext.Provider value={user.meshColor ?? DEFAULT_MESH_COLOR}>
      <div className="shell">
        <aside className="sidebar" data-menu={menuOpen ? 'open' : undefined}>
          <h1 className="wordmark"><Logo />Meshary</h1>
          <button type="button" className="icon-button menu-toggle" aria-expanded={menuOpen} aria-controls="main-menu"
            aria-label="Open menu" onClick={() => setMenuOpen(true)}>
            <Menu size={20} aria-hidden="true" />
          </button>
          {menuOpen && <div className="menu-backdrop" aria-hidden="true" onClick={() => setMenuOpen(false)} />}
          {/* On phones a drawer from the right, like the edit sheets; on wider screens its contents are the sidebar itself. */}
          <div className="sidebar-menu" id="main-menu" role={menuOpen ? 'dialog' : undefined} aria-modal={menuOpen || undefined} aria-label={menuOpen ? 'Menu' : undefined}>
          <div className="panel-head menu-head">
            <h2>Menu</h2>
            <button ref={menuClose} type="button" className="close-button" aria-label="Close menu" title="Close" onClick={() => setMenuOpen(false)}>
              <X size={16} aria-hidden="true" />Close
            </button>
          </div>
          <nav aria-label="Main">
            {items.map(({ id, label, Icon }) => (
              <button key={id} type="button" className="nav-item" aria-current={view === id ? 'page' : undefined} onClick={() => go(id)}>
                <Icon size={18} aria-hidden="true" /><span className="nav-text">{label}</span>
              </button>
            ))}
          </nav>
          <div className="sidebar-collections" ref={setCollectionsSlot} />
          <div className="whoami">
            <button type="button" className="nav-item" aria-current={view === 'settings' ? 'page' : undefined} onClick={() => go('settings')}>
              <Settings size={18} aria-hidden="true" /><span className="nav-text">Settings</span>
            </button>
            {user.role === 'ADMIN' && (
              <nav className="menu-sections" aria-label="Settings sections in the menu">
                {sections.map(({ id, label, Icon }) => (
                  <button key={id} type="button" className="nav-item" onClick={() => goToSection(id)}><Icon size={16} aria-hidden="true" />{label}</button>
                ))}
              </nav>
            )}
            <span>Signed in as <strong>{user.username}</strong>.</span>
            <button type="button" className="nav-item" onClick={signOut} disabled={busy}><LogOut size={18} aria-hidden="true" /><span className="nav-text">Sign out</span></button>
          </div>
          </div>
        </aside>
        <main className="page" inert={menuOpen}>
          <div hidden={view !== 'library'}><ModelLibrary refreshSession={refresh} collectionsSlot={collectionsSlot} /></div>
          <div className="settings" hidden={view !== 'settings'}>
            <header className="settings-header">
              <h2 className="page-title">Settings</h2>
              <p>{user.role === 'ADMIN' ? 'Your account, the people who use this Meshary and its storage.' : 'Your account and password.'}</p>
            </header>
            {user.role === 'ADMIN' && (
              <nav className="settings-nav" aria-label="Settings sections">
                {sections.map(({ id, label, Icon }) => (
                  <a key={id} href={`?view=settings&section=${id}`} className="nav-item" onClick={(event) => {
                    event.preventDefault()
                    goToSection(id)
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
