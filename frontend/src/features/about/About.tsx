import { useEffect, useState } from 'react'
import { ChevronRight, Code, Globe, Heart } from 'lucide-react'
import { api } from '../../api/client'

const SOURCE = 'https://github.com/kosa12/meshary'
const DONATE = 'https://github.com/sponsors/kosa12'

export function About() {
  const [version, setVersion] = useState<string | null>(null)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    const abort = new AbortController()
    fetch(`${api}/about`, { signal: abort.signal })
      .then((response) => response.ok ? response.json() as Promise<{ version: string }> : Promise.reject(new Error('about')))
      .then((about) => setVersion(about.version))
      .catch(() => { if (!abort.signal.aborted) setFailed(true) })
    return () => abort.abort()
  }, [])

  return (
    <section aria-labelledby="about-title" className="settings-section" id="settings-about">
      <header className="settings-section-head">
        <h2 id="about-title">About</h2>
        <p>Meshary is free software, released under the GNU Affero General Public License.</p>
      </header>
      <div className="settings-panel">
        <p className="settings-row"><span>Version</span><strong>{failed ? 'Unavailable' : version ?? 'Loading…'}</strong></p>
        <a className="settings-action" href={SOURCE} target="_blank" rel="noopener noreferrer">
          <Code size={16} aria-hidden="true" />Source code<ChevronRight size={16} aria-hidden="true" className="chevron" />
        </a>
        <p className="settings-row"><span className="row-label"><Globe size={16} aria-hidden="true" />Website</span><strong>Coming soon</strong></p>
        <a className="settings-action" href={DONATE} target="_blank" rel="noopener noreferrer">
          <Heart size={16} aria-hidden="true" />Donate<ChevronRight size={16} aria-hidden="true" className="chevron" />
        </a>
      </div>
    </section>
  )
}
