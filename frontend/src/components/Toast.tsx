import { useEffect, useRef, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { CircleAlert, CircleCheck, X } from 'lucide-react'

function region() {
  let element = document.getElementById('toasts')
  if (!element) {
    element = document.createElement('div')
    element.id = 'toasts'
    element.className = 'toast-region'
    // A popover lives in the browser's top layer, so a toast is never hidden behind an open dialog or drawer.
    element.setAttribute('popover', 'manual')
    document.body.append(element)
  }
  return element
}

/**
 * Shows a message in the corner stack while it is rendered. The owner keeps the message in its own state and clears it
 * in `onClose`: confirmations close themselves after a few seconds, errors stay until dismissed.
 */
export function Toast({ tone = 'success', onClose, children }: { tone?: 'success' | 'error'; onClose: () => void; children: ReactNode }) {
  const close = useRef(onClose)
  close.current = onClose

  useEffect(() => {
    if (tone === 'error') return
    const timer = setTimeout(() => close.current(), 5000)
    return () => clearTimeout(timer)
  }, [tone, children])

  // Show (again) on every message: the top layer stacks in the order things were opened, and a dialog may have opened since.
  useEffect(() => {
    const element = region()
    try {
      if (element.matches(':popover-open')) element.hidePopover()
      element.showPopover?.()
    } catch {
      // No popover support: the fixed position and z-index still apply.
    }
  }, [children])

  const Icon = tone === 'error' ? CircleAlert : CircleCheck
  return createPortal(
    <div className={`toast ${tone}`} role={tone === 'error' ? 'alert' : 'status'}>
      <Icon size={18} aria-hidden="true" className="toast-icon" />
      <div className="toast-message">{children}</div>
      <button type="button" className="toast-close" aria-label="Dismiss notification" onClick={() => close.current()}>
        <X size={16} aria-hidden="true" />
      </button>
    </div>,
    region(),
  )
}
