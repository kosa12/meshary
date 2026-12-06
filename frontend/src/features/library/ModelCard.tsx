import { Children, type ReactNode } from 'react'
import { Eye, FilePlus2, FolderOpen, History, Pencil, Star, Tags, Trash2, type LucideIcon } from 'lucide-react'
import { LabelChips } from '../labels'
import { ModelThumbnail } from './ModelThumbnail'
import type { LibraryModel } from './types'

function Action({ Icon, label, onClick, disabled, danger }: { Icon: LucideIcon; label: string; onClick: () => void; disabled: boolean; danger?: boolean }) {
  return (
    <button type="button" className={danger ? 'icon-button danger-quiet' : 'icon-button'} disabled={disabled} onClick={onClick} aria-label={label} title={label}>
      <Icon size={16} aria-hidden="true" />
    </button>
  )
}

export function ModelCard({ item, disabled, selected, onSelect, filesOpen, onFiles, onPreview, onHistory, onNewDraft, onFavorite, onOrganize, onEdit, onDelete, children }: {
  item: LibraryModel
  disabled: boolean
  selected: boolean
  onSelect: (selected: boolean) => void
  filesOpen: boolean
  onFiles: () => void
  onPreview: () => void
  onHistory: () => void
  onNewDraft: () => void
  onFavorite: () => void
  onOrganize: () => void
  onEdit: () => void
  onDelete: () => void
  children?: ReactNode
}) {
  const state = item.revision !== null ? `Published r${item.revision}` : item.draftId ? 'Draft' : null
  return (
    <article className={selected ? 'model selected' : 'model'}>
      <div className="model-media">
        <ModelThumbnail model={item} />
        <input type="checkbox" className="model-select" checked={selected} disabled={disabled}
          onChange={(event) => onSelect(event.target.checked)} aria-label={`Select ${item.title}`} />
        <button type="button" className={item.favorite ? 'model-favorite on' : 'model-favorite'} disabled={disabled}
          aria-label={`Favorite ${item.title}`} aria-pressed={item.favorite} onClick={onFavorite}>
          <Star size={18} aria-hidden="true" fill={item.favorite ? 'currentColor' : 'none'} />
        </button>
        <div className="model-actions">
          {(item.draftId ? !filesOpen : item.revision !== null) && <Action Icon={Eye} label={`Preview ${item.title}`} disabled={disabled} onClick={onPreview} />}
          {item.draftId && !filesOpen && <Action Icon={FolderOpen} label={`Files for ${item.title}`} disabled={disabled} onClick={onFiles} />}
          {item.revision !== null && <Action Icon={History} label={`History of ${item.title}`} disabled={disabled} onClick={onHistory} />}
          {!item.draftId && item.revision !== null && <Action Icon={FilePlus2} label={`New draft for ${item.title}`} disabled={disabled} onClick={onNewDraft} />}
          <Action Icon={Tags} label={`Organize ${item.title}`} disabled={disabled} onClick={onOrganize} />
          <Action Icon={Pencil} label={`Edit ${item.title}`} disabled={disabled} onClick={onEdit} />
          <Action Icon={Trash2} label={`Delete ${item.title}`} disabled={disabled} onClick={onDelete} danger />
        </div>
      </div>
      <div className="model-body">
        <h3 title={item.title}>{item.title}</h3>
        <p className="model-description">{item.description}</p>
        <div className="model-chips"><LabelChips collections={item.collections} tags={item.tags} /></div>
        <p className="model-foot">
          {state && <span className={item.revision !== null ? 'model-state published' : 'model-state'}>{state}</span>}
          {item.revision !== null && item.draftId && <span className="model-state">New draft</span>}
          <time dateTime={new Date(item.updatedAt).toISOString()}>{new Date(item.updatedAt).toLocaleDateString()}</time>
        </p>
      </div>
      {Children.toArray(children).length > 0 && (
        <div className="model-panel">
          <p className="drawer-title">{item.title}</p>
          {children}
        </div>
      )}
    </article>
  )
}
