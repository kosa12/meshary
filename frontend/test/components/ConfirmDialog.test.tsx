import { describe, expect, test } from 'bun:test'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useConfirm } from '../../src/components/ConfirmDialog'

function Harness({ onResult }: { onResult: (confirmed: boolean) => void }) {
  const { confirm, dialog } = useConfirm()
  return (
    <>
      {dialog}
      <button onClick={async () => onResult(await confirm({ title: 'Delete 3 models?', message: 'This cannot be undone.', confirmLabel: 'Delete 3 models' }))}>ask</button>
    </>
  )
}

describe('useConfirm', () => {
  test('shows the question in a modal dialog and resolves true on confirm', async () => {
    const results: boolean[] = []
    const user = userEvent.setup()
    render(<Harness onResult={(value) => results.push(value)} />)
    expect(screen.queryByRole('alertdialog')).toBeNull()
    await user.click(screen.getByRole('button', { name: 'ask' }))
    const dialog = await screen.findByRole('alertdialog')
    expect((dialog as HTMLDialogElement).open).toBe(true)
    expect(dialog.getAttribute('aria-labelledby')).toBe('confirm-title')
    expect(screen.getByRole('heading', { name: 'Delete 3 models?' })).toBeTruthy()
    expect(screen.getByText('This cannot be undone.')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Delete 3 models' }))
    await waitFor(() => expect(results).toEqual([true]))
    expect(screen.queryByRole('alertdialog')).toBeNull()
  })

  test('resolves false on Cancel and on Escape', async () => {
    const results: boolean[] = []
    const user = userEvent.setup()
    render(<Harness onResult={(value) => results.push(value)} />)
    await user.click(screen.getByRole('button', { name: 'ask' }))
    await user.click(await screen.findByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(results).toEqual([false]))

    await user.click(screen.getByRole('button', { name: 'ask' }))
    const dialog = await screen.findByRole('alertdialog') as HTMLDialogElement
    dialog.close()
    fireEvent(dialog, new Event('close'))
    await waitFor(() => expect(results).toEqual([false, false]))
    expect(screen.queryByRole('alertdialog')).toBeNull()
  })

  test('leaving the page cancels an open question', async () => {
    const results: boolean[] = []
    const user = userEvent.setup()
    const { unmount } = render(<Harness onResult={(value) => results.push(value)} />)
    await user.click(screen.getByRole('button', { name: 'ask' }))
    await screen.findByRole('alertdialog')
    unmount()
    await waitFor(() => expect(results).toEqual([false]))
  })
})
