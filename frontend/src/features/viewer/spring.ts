/** Spring physics in the terms SwiftUI uses: response is the period in seconds, damping 1 settles without overshoot. */
export type Spring = { response: number; damping: number }

/** A small, visible overshoot, between the snappy and bouncy springs of iOS. */
export const SPRING: Spring = { response: 0.45, damping: 0.75 }

/** One integration step towards target; returns the new position and velocity (units per second). */
export function step(position: number, velocity: number, target: number, seconds: number, { response, damping }: Spring = SPRING): [number, number] {
  const stiffness = (2 * Math.PI / response) ** 2
  const friction = 4 * Math.PI * damping / response
  const next = velocity + (-stiffness * (position - target) - friction * velocity) * seconds
  return [position + next * seconds, next]
}

export const settled = (position: number, velocity: number, target: number) => Math.abs(position - target) < 0.5 && Math.abs(velocity) < 10

/** How far past an edge content shows when pulled by offset: Apple's rubber band, with diminishing give up to the size. */
export const rubberBand = (offset: number, size: number) =>
  Math.sign(offset) * (1 - 1 / (Math.abs(offset) * 0.55 / size + 1)) * size

/** Where a flick at velocity (units per second) comes to rest under the iOS scroll deceleration rate. */
export const projection = (velocity: number, rate = 0.998) => velocity / 1000 * rate / (1 - rate)
