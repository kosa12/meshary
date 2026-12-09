import { describe, expect, test } from 'bun:test'
import { projection, rubberBand, settled, SPRING, step } from '../../../src/features/viewer/spring'

describe('spring', () => {
  test('settles on the target with a small overshoot, in under a second', () => {
    let [position, velocity, seconds, highest] = [0, 0, 0, 0]
    while (!settled(position, velocity, 100) && seconds < 5) {
      [position, velocity] = step(position, velocity, 100, 1 / 240)
      seconds += 1 / 240
      highest = Math.max(highest, position)
    }
    expect(seconds).toBeLessThan(1)
    expect(highest).toBeGreaterThan(101)
    expect(highest).toBeLessThan(105)
  })

  test('with damping 1 it does not overshoot', () => {
    let [position, velocity, highest] = [0, 0, 0]
    for (let i = 0; i < 2000; i++) {
      [position, velocity] = step(position, velocity, 100, 1 / 1000, { ...SPRING, damping: 1 })
      highest = Math.max(highest, position)
    }
    expect(highest).toBeLessThanOrEqual(100.001)
  })

  test('the rubber band gives less and less, never past the size', () => {
    expect(rubberBand(0, 500)).toBe(0)
    expect(rubberBand(10, 500)).toBeCloseTo(5.4, 1)
    expect(rubberBand(-10, 500)).toBeCloseTo(-5.4, 1)
    expect(rubberBand(1000, 500)).toBeLessThan(500 * 0.55)
    expect(rubberBand(1e9, 500)).toBeLessThan(500)
  })

  test('a flick glides on in its direction, as far as iOS decelerates it', () => {
    expect(projection(1000)).toBeCloseTo(499, 0)
    expect(projection(-1000)).toBeCloseTo(-499, 0)
    expect(projection(0)).toBe(0)
  })
})
