import { describe, expect, test } from 'bun:test'
import { titleFromFile } from '../../../src/features/library/titleFromFile'

describe('titleFromFile', () => {
  test('drops the extension and turns separators into spaces', () => {
    expect(titleFromFile('planetary_gearbox-v2.stl')).toBe('Planetary gearbox v2')
    expect(titleFromFile('Handle (1).step')).toBe('Handle (1)')
    expect(titleFromFile('USB-A.3mf')).toBe('USB A')
    expect(titleFromFile('my.part__final..stl')).toBe('My part final')
  })
  test('uses the folder name for a picked folder, and survives odd names', () => {
    expect(titleFromFile('cable_clip/parts/body.stl')).toBe('Cable clip')
    expect(titleFromFile('.stl')).toBe('')
    expect(titleFromFile('noextension')).toBe('Noextension')
    expect(titleFromFile('a'.repeat(300) + '.stl')).toHaveLength(120)
  })
})
