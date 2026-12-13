import { Children, type MouseEvent, type ReactNode } from 'react'
import { Eye, FilePlus2, FolderOpen, History, Pencil, Star, Tags, Trash2, type LucideIcon } from 'lucide-react'
import { LabelChips } from '../labels'
import { plainClick } from '../../lib/url'
import { ModelThumbnail } from './ModelThumbnail'
import type { LibraryModel } from './types'

/**
 * A plain click runs the action in the page; the link lets a middle click or Ctrl-click open it in a new tab.
 * While the card is disabled a plain click does nothing, but a new tab can still be opened.
 */
const follow = (onClick: () => void, disabled: boolean) => (event: MouseEvent) => {
  if (!plainClick(event)) return
  event.preventDefault()
  if (!disabled) onClick()
}

function Action({ Icon, label, onClick, disabled, danger, href }: { Icon: LucideIcon; label: string; onClick: () => void; disabled: boolean; danger?: boolean; href?: string }) {
  if (href && !disabled) {
    return (
      <a href={href} className="icon-button" onClick={follow(onClick, disabled)} aria-label={label} title={label}>
        <Icon size={16} aria-hidden="true" />
      </a>
    )
  }
  return (
    <button type="button" className={danger ? 'icon-button danger-quiet' : 'icon-button'} disabled={disabled} onClick={onClick} aria-label={label} title={label}>
      <Icon size={16} aria-hidden="true" />
    </button>
  )
}

export function ModelCard({ item, disabled, selected, onSelect, filesOpen, hrefs, onFiles, onPreview, onHistory, onNewDraft, onFavorite, onOrganize, onEdit, onDelete, children }: {
  item: LibraryModel
  /** Addresses of the card's panels, for opening them in a new tab. */
  hrefs: { preview: string; files: string; history: string; organize: string }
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
  const previewable = item.draftId !== null || item.revision !== null
  return (
    <article className={selected ? 'model selected' : 'model'}>
      <div className="model-media">
        {/* The title is the card's link for keyboards and screen readers; the picture is a second target for the mouse. */}
        {previewable
          ? <a href={hrefs.preview} tabIndex={-1} aria-hidden="true" onClick={follow(onPreview, disabled)}><ModelThumbnail model={item} /></a>
          : <ModelThumbnail model={item} />}
        <input type="checkbox" className="model-select" checked={selected} disabled={disabled}
          onChange={(event) => onSelect(event.target.checked)} aria-label={`Select ${item.title}`} />
        <button type="button" className={item.favorite ? 'model-favorite on' : 'model-favorite'} disabled={disabled}
          aria-label={`Favorite ${item.title}`} aria-pressed={item.favorite} onClick={onFavorite}>
          <Star size={18} aria-hidden="true" fill={item.favorite ? 'currentColor' : 'none'} />
        </button>
        <div className="model-actions">
          {(item.draftId ? !filesOpen : item.revision !== null) && <Action Icon={Eye} label={`Preview ${item.title}`} disabled={disabled} onClick={onPreview} href={hrefs.preview} />}
          <Action Icon={Tags} label={`Organize ${item.title}`} disabled={disabled} onClick={onOrganize} href={hrefs.organize} />
          <Action Icon={Pencil} label={`Edit ${item.title}`} disabled={disabled} onClick={onEdit} />
          <Action Icon={Trash2} label={`Delete ${item.title}`} disabled={disabled} onClick={onDelete} danger />
        </div>
      </div>
      <div className="model-body">
        <h3 title={item.title}>{previewable ? <a href={hrefs.preview} onClick={follow(onPreview, disabled)}>{item.title}</a> : item.title}</h3>
        <p className="model-description">{item.description}</p>
        <div className="model-chips"><LabelChips collections={item.collections} tags={item.tags} /></div>
        <p className="model-foot">
          {state && <span className={item.revision !== null ? 'model-state published' : 'model-state'}>{state}</span>}
          {item.revision !== null && item.draftId && <span className="model-state">Draft open</span>}
          <time dateTime={new Date(item.updatedAt).toISOString()}>{new Date(item.updatedAt).toLocaleDateString()}</time>
        </p>
        <div className="revision-actions">
          {item.draftId && <a href={hrefs.files} aria-disabled={disabled} onClick={follow(onFiles, disabled)}
            aria-label={`Edit draft files for ${item.title}`}><FolderOpen size={16} aria-hidden="true" />Edit draft</a>}
          {!item.draftId && item.revision !== null && <button type="button" disabled={disabled} onClick={onNewDraft}
            title={`Copy the files from r${item.revision} into an editable draft`} aria-label={`New draft for ${item.title}`}>
            <FilePlus2 size={16} aria-hidden="true" />New draft</button>}
          {item.revision !== null && <a href={hrefs.history} aria-disabled={disabled} onClick={follow(onHistory, disabled)}
            aria-label={`History of ${item.title}`}><History size={16} aria-hidden="true" />History</a>}
        </div>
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
