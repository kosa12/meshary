import { projection, rubberBand, settled, step } from './spring'

export type StripMotion = { centre: (item: HTMLElement) => void; dispose: () => void }

/**
 * Gives a horizontally scrolling strip spring motion for the mouse: a drag glides on after release and settles on an
 * item's edge, pulling past either end stretches and springs back, and the wheel and centre() move it on a spring.
 * Touch and trackpads keep the system's own scrolling. With reduced motion the strip moves without animation.
 * Items are its children; the strip must be positioned so their offsetLeft counts from it.
 */
export function springStrip(strip: HTMLElement): StripMotion {
  const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
  // position is where the content would be with no edges; past an edge the rest shows as a rubber-band pull.
  const motion = { position: strip.scrollLeft, velocity: 0, target: strip.scrollLeft, frame: 0 }
  let drag: { x: number; position: number; moved: boolean; samples: Array<[number, number]> } | null = null
  const max = () => strip.scrollWidth - strip.clientWidth
  const clamp = (value: number) => Math.min(Math.max(value, 0), max())

  function show() {
    const inside = clamp(motion.position)
    strip.scrollLeft = inside
    const pull = rubberBand(motion.position - inside, strip.clientWidth)
    strip.style.setProperty('--pull', `${-pull}px`)
  }

  function stop() {
    cancelAnimationFrame(motion.frame)
    motion.frame = 0
  }

  /** Picks up scrolling done by the system (trackpad, touch, scrollbar) before moving on from there. */
  function sync() {
    if (motion.frame || drag) return
    motion.position = motion.target = strip.scrollLeft
    motion.velocity = 0
  }

  function moveTo(target: number, velocity = motion.velocity) {
    motion.target = target
    motion.velocity = velocity
    if (reduced) {
      motion.position = target
      motion.velocity = 0
      show()
      return
    }
    if (motion.frame) return
    let last = performance.now()
    const tick = (now: number) => {
      const seconds = Math.min((now - last) / 1000, 1 / 30)
      last = now
      // Small steps keep the spring stable on slow frames.
      for (let i = 0; i < 4; i++) [motion.position, motion.velocity] = step(motion.position, motion.velocity, motion.target, seconds / 4)
      if (settled(motion.position, motion.velocity, motion.target)) {
        motion.position = motion.target
        motion.velocity = 0
        motion.frame = 0
        show()
        return
      }
      show()
      motion.frame = requestAnimationFrame(tick)
    }
    motion.frame = requestAnimationFrame(tick)
  }

  /** The item edge nearest to a resting point, so a flick stops with an item aligned to the left. */
  function nearestEdge(point: number) {
    const edges = [...strip.children].map((item) => clamp((item as HTMLElement).offsetLeft - (strip.firstElementChild as HTMLElement).offsetLeft))
    return edges.reduce((best, edge) => Math.abs(edge - point) < Math.abs(best - point) ? edge : best, clamp(point))
  }

  const down = (event: PointerEvent) => {
    if (event.pointerType !== 'mouse' || event.button !== 0) return
    sync()
    stop()
    drag = { x: event.clientX, position: motion.position, moved: false, samples: [[event.timeStamp, event.clientX]] }
  }
  const move = (event: PointerEvent) => {
    if (!drag) return
    if (!drag.moved && Math.abs(event.clientX - drag.x) > 4) {
      drag.moved = true
      strip.setPointerCapture(event.pointerId)
      strip.dataset.dragging = ''
    }
    if (!drag.moved) return
    drag.samples = [...drag.samples.filter(([time]) => event.timeStamp - time < 100), [event.timeStamp, event.clientX]]
    motion.position = drag.position - (event.clientX - drag.x)
    show()
  }
  const up = (event: PointerEvent) => {
    delete strip.dataset.dragging
    const ended = drag
    // The click that follows a drag arrives straight after this; forget the drag after it, even if none comes.
    setTimeout(() => { if (drag === ended) drag = null })
    if (!ended?.moved) return
    const [first, last] = [ended.samples[0], ended.samples.at(-1)!]
    const elapsed = last[0] - first[0]
    const velocity = elapsed > 0 && event.timeStamp - last[0] < 60 ? -(last[1] - first[1]) / elapsed * 1000 : 0
    moveTo(nearestEdge(motion.position + projection(velocity)), velocity)
  }
  const cancel = () => {
    delete strip.dataset.dragging
    drag = null
    moveTo(clamp(motion.position), 0)
  }
  const click = (event: MouseEvent) => {
    if (drag?.moved) {
      event.preventDefault()
      event.stopPropagation()
    }
    drag = null
  }
  // A mouse wheel scrolls the strip sideways while it can still move that way; at either end the page scrolls instead.
  const wheel = (event: WheelEvent) => {
    if (event.deltaX !== 0 || event.deltaY === 0 || event.ctrlKey) return
    sync()
    const from = motion.frame ? motion.target : strip.scrollLeft
    const room = event.deltaY < 0 ? from > 0 : from < max() - 1
    if (!room) return
    event.preventDefault()
    const lines = event.deltaMode === WheelEvent.DOM_DELTA_LINE ? 40 : 1
    moveTo(clamp(from + event.deltaY * lines))
  }

  strip.addEventListener('pointerdown', down)
  strip.addEventListener('pointermove', move)
  strip.addEventListener('pointerup', up)
  strip.addEventListener('pointercancel', cancel)
  strip.addEventListener('click', click, true)
  strip.addEventListener('wheel', wheel, { passive: false })
  return {
    centre(item) {
      sync()
      moveTo(clamp(item.offsetLeft - (strip.firstElementChild as HTMLElement).offsetLeft + item.offsetWidth / 2 - strip.clientWidth / 2))
    },
    dispose() {
      stop()
      strip.removeEventListener('pointerdown', down)
      strip.removeEventListener('pointermove', move)
      strip.removeEventListener('pointerup', up)
      strip.removeEventListener('pointercancel', cancel)
      strip.removeEventListener('click', click, true)
      strip.removeEventListener('wheel', wheel)
    },
  }
}
