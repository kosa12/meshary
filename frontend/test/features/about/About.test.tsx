import { describe, expect, test } from 'bun:test'
import { render, screen } from '@testing-library/react'
import { About } from '../../../src/features/about/About'
import { installFetch, problem } from '../../support/fakeApi'

describe('About', () => {
  test('shows the version, the source and donate links and that the website is not ready', async () => {
    installFetch(['GET', /\/about$/, () => ({ version: '0.0.1' })])
    render(<About />)
    expect(await screen.findByText('0.0.1')).toBeTruthy()
    const source = screen.getByRole('link', { name: 'Source code' })
    expect(source.getAttribute('href')).toBe('https://github.com/kosa12/meshary')
    expect(source.getAttribute('rel')).toContain('noopener')
    expect(screen.getByRole('link', { name: 'Donate' }).getAttribute('href')).toBe('https://github.com/sponsors/kosa12')
    expect(screen.getByText('Coming soon')).toBeTruthy()
    expect(screen.queryByRole('link', { name: /Website/ })).toBeNull()
  })

  test('says the version is unavailable when it cannot be loaded', async () => {
    installFetch(['GET', /\/about$/, () => problem(500, 'Broken')])
    render(<About />)
    expect(await screen.findByText('Unavailable')).toBeTruthy()
  })
})
