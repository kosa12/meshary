import { useEffect, useRef, type ReactNode } from 'react'
import { X } from 'lucide-react'

/** A modal dialog with a title and a close button; Escape and the close button both call `onClose`. */
export function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const dialog = ref.current
    if (dialog && !dialog.open) dialog.showModal?.()
  }, [])
  return (
    <dialog ref={ref} className="sheet" aria-labelledby="sheet-title" onClose={onClose} onCancel={(event) => { event.preventDefault(); onClose() }}>
      <div className="panel-head">
        <h2 id="sheet-title">{title}</h2>
        <button type="button" className="close-button" aria-label={`Close ${title.toLowerCase()}`} title="Close" onClick={onClose}>
          <X size={16} aria-hidden="true" />Close
        </button>
      </div>
      {children}
    </dialog>
  )
}
