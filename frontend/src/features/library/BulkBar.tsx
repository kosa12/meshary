import { useState } from 'react'
import type { LabelRef } from '../labels'

export type BulkAction = 'ADD_COLLECTION' | 'REMOVE_COLLECTION' | 'ADD_TAG' | 'REMOVE_TAG' | 'FAVORITE' | 'UNFAVORITE' | 'DELETE'

const actions: Array<{ value: BulkAction; text: string; needs?: 'collections' | 'tags' }> = [
  { value: 'ADD_COLLECTION', text: 'Add to collection', needs: 'collections' },
  { value: 'REMOVE_COLLECTION', text: 'Remove from collection', needs: 'collections' },
  { value: 'ADD_TAG', text: 'Add tag', needs: 'tags' },
  { value: 'REMOVE_TAG', text: 'Remove tag', needs: 'tags' },
  { value: 'FAVORITE', text: 'Favorite' },
  { value: 'UNFAVORITE', text: 'Unfavorite' },
  { value: 'DELETE', text: 'Delete' },
]

export function BulkBar({ selected, visible, busy, collections, tags, onSelectAll, onClear, onApply }: {
  selected: number
  visible: number
  busy: boolean
  collections: LabelRef[]
  tags: LabelRef[]
  onSelectAll: () => void
  onClear: () => void
  onApply: (action: BulkAction, label: string) => void
}) {
  const [action, setAction] = useState<BulkAction>('ADD_COLLECTION')
  const [label, setLabel] = useState('')
  const needs = actions.find((entry) => entry.value === action)?.needs
  const options = needs === 'collections' ? collections : needs === 'tags' ? tags : []

  return (
    <form aria-label="Bulk actions" className={selected > 0 ? 'bulk-bar active' : 'bulk-bar'} onSubmit={(event) => { event.preventDefault(); onApply(action, label) }}>
      <p role="status" className="bulk-count">{selected} of {visible} {visible === 1 ? 'model' : 'models'} selected</p>
      <button type="button" className="ghost" disabled={busy || selected === visible} onClick={onSelectAll}>Select all on this page</button>
      <button type="button" className="ghost bulk-clear" disabled={busy || selected === 0} onClick={onClear}>Clear selection</button>
      {selected > 0 && <>
        <label>Action<select value={action} disabled={busy} onChange={(event) => { setAction(event.target.value as BulkAction); setLabel('') }}>
          {actions.map((entry) => <option key={entry.value} value={entry.value}>{entry.text}</option>)}
        </select></label>
        {needs && <label>{needs === 'collections' ? 'Collection' : 'Tag'}<select value={label} disabled={busy}
          onChange={(event) => setLabel(event.target.value)}>
          <option value="">Choose…</option>{options.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
        </select></label>}
        <button type="submit" disabled={busy || (needs !== undefined && label === '')}>Apply to {selected} {selected === 1 ? 'model' : 'models'}</button>
      </>}
    </form>
  )
}
