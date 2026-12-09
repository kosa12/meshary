import { GlobalRegistrator } from '@happy-dom/global-registrator'

GlobalRegistrator.register({ url: 'http://localhost/' })
// Importing after registration lets Testing Library find a document and register its own automatic cleanup.
await import('@testing-library/react')

// Components keep their state in the address; each test starts from a clean one.
const { afterEach } = await import('bun:test')
afterEach(() => window.history.replaceState(null, '', '/'))
