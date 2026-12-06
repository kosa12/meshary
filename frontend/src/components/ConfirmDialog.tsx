import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'

export type ConfirmOptions = { title: string; message: string; confirmLabel: string }

/**
 * Asks the user to confirm a destructive action in a modal dialog.
 * Render the returned `dialog` once; `confirm()` resolves true only when the confirm button is pressed.
 * Cancel, Escape, and leaving the page all resolve false.
 */
export function useConfirm() {
  const [options, setOptions] = useState<ConfirmOptions | null>(null)
  const dialogRef = useRef<HTMLDialogElement>(null)
  const resolver = useRef<((confirmed: boolean) => void) | null>(null)

  const settle = useCallback((confirmed: boolean) => {
    resolver.current?.(confirmed)
    resolver.current = null
    setOptions(null)
  }, [])

  const confirm = useCallback((next: ConfirmOptions) => new Promise<boolean>((resolve) => {
    resolver.current?.(false)
    resolver.current = resolve
    setOptions(next)
  }), [])

  useEffect(() => {
    if (options && dialogRef.current && !dialogRef.current.open) dialogRef.current.showModal()
  }, [options])

  useEffect(() => () => settle(false), [settle])

  const dialog: ReactNode = options && (
    <dialog ref={dialogRef} className="confirm-dialog" role="alertdialog" aria-labelledby="confirm-title"
      aria-describedby="confirm-message" onClose={() => settle(false)}>
      <h3 id="confirm-title">{options.title}</h3>
      <p id="confirm-message">{options.message}</p>
      <div className="model-actions">
        <button type="button" autoFocus onClick={() => dialogRef.current?.close()}>Cancel</button>
        <button type="button" className="danger" onClick={() => { settle(true); dialogRef.current?.close() }}>{options.confirmLabel}</button>
      </div>
    </dialog>
  )

  return { confirm, dialog }
}
