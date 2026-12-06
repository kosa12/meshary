import { useState } from 'react'
import { Toast } from '../../components/Toast'
import { requireSuccess, write } from '../../api/client'
import { DEFAULT_MESH_COLOR } from '../../lib/meshColor'
import { useTheme, type Theme } from '../../lib/theme'
import type { CurrentUser } from '../auth/types'

const THEMES: { value: Theme; label: string }[] = [
  { value: 'system', label: 'Same as device' }, { value: 'light', label: 'Light' }, { value: 'dark', label: 'Dark' },
]

export function Appearance({ user, refreshSession }: { user: CurrentUser; refreshSession: () => Promise<void> }) {
  const [theme, setTheme] = useTheme()
  const saved = user.meshColor ?? DEFAULT_MESH_COLOR
  const [color, setColor] = useState(saved)
  const [busy, setBusy] = useState(false)
  const [feedback, setFeedback] = useState<{ message: string; error: boolean } | null>(null)

  async function save(next: string) {
    setBusy(true)
    setFeedback(null)
    try {
      const fields = new FormData()
      fields.set('color', next)
      await requireSuccess(await write('POST', '/me/mesh-color', fields))
      await refreshSession()
      setColor(next)
      setFeedback({ message: 'Model color saved.', error: false })
    } catch {
      setFeedback({ message: 'Could not save the model color. Try again.', error: true })
    } finally {
      setBusy(false)
    }
  }

  return (
    <section aria-labelledby="appearance-title" className="settings-section" id="settings-appearance">
      <header className="settings-section-head">
        <h2 id="appearance-title">Appearance</h2>
        <p>How Meshary and your 3D previews look.</p>
      </header>
      <div className="settings-panel">
        <div className="settings-row">
          <div className="settings-label"><span>Theme</span><small>Remembered in this browser only.</small></div>
          <div className="settings-choices" role="radiogroup" aria-label="Theme">
            {THEMES.map(({ value, label }) => (
              <label key={value} className="check"><input type="radio" name="theme" checked={theme === value} onChange={() => setTheme(value)} />{label}</label>
            ))}
          </div>
        </div>
        <div className="settings-row">
          <div className="settings-label"><span>Model color</span><small>What previews start with. Saved to your account.</small></div>
          <div className="settings-choices">
            <input type="color" aria-label="Model color" value={color} onChange={(event) => setColor(event.target.value)} />
            <button type="button" disabled={busy || color === saved} onClick={() => void save(color)}>Save color</button>
            <button type="button" disabled={busy || saved === DEFAULT_MESH_COLOR} onClick={() => void save(DEFAULT_MESH_COLOR)}>Reset to default</button>
          </div>
        </div>
      </div>
      {feedback && <Toast tone={feedback.error ? 'error' : 'success'} onClose={() => setFeedback(null)}>{feedback.message}</Toast>}
    </section>
  )
}
