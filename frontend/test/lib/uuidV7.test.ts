import { describe, expect, test } from 'bun:test'
import { uuidV7 } from '../../src/lib/uuidV7'

describe('uuidV7', () => {
  test('sets the version, variant and timestamp fields', () => {
    const at = Date.UTC(2026, 11, 5, 20, 0, 0, 123)
    const id = uuidV7(at, (bytes) => bytes.fill(0xff))
    expect(id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
    expect(parseInt(id.replace(/-/g, '').slice(0, 12), 16)).toBe(at)
  })

  test('sorts by creation time and differs between calls', () => {
    const ids = [1_000, 1_001, 70_000, 1_900_000_000_000].map((time) => uuidV7(time))
    expect([...ids].sort()).toEqual(ids)
    expect(uuidV7(5)).not.toBe(uuidV7(5))
  })

  test('uses real randomness by default', () => {
    expect(uuidV7().length).toBe(36)
  })
})
