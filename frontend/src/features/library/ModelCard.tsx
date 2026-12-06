import type { ReactNode } from 'react'
import { LabelChips } from '../labels'
import { ModelThumbnail } from './ModelThumbnail'
import type { LibraryModel } from './types'

export function ModelCard({ item, disabled, selected, onSelect, filesOpen, onFiles, onHistory, onNewDraft, onFavorite, onOrganize, onEdit, onDelete, children }: {
  item: LibraryModel
  disabled: boolean
  selected: boolean
  onSelect: (selected: boolean) => void
  filesOpen: boolean
  onFiles: () => void
  onHistory: () => void
  onNewDraft: () => void
  onFavorite: () => void
  onOrganize: () => void
  onEdit: () => void
  onDelete: () => void
  children?: ReactNode
}) {
  return (
    <article className="model">
      <label className="check"><input type="checkbox" checked={selected} disabled={disabled}
        onChange={(event) => onSelect(event.target.checked)} aria-label={`Select ${item.title}`} /> Select</label>
      <div className="model-heading">
        <ModelThumbnail model={item} />
        <h3>{item.title}</h3>
      </div>
      {item.revision !== null && <p>Published r{item.revision}</p>}
      {item.draftId && <p>{item.revision === null ? 'Draft' : 'New draft'}</p>}
      <LabelChips collections={item.collections} tags={item.tags} />
      {item.description && <p className="model-description">{item.description}</p>}
      {item.author && <p>Author: {item.author}</p>}
      {item.license && <p>License: {item.license}</p>}
      {item.sourceUrl && <p><a href={item.sourceUrl} target="_blank" rel="noreferrer">Original source</a></p>}
      <p>Updated <time dateTime={new Date(item.updatedAt).toISOString()}>{new Date(item.updatedAt).toLocaleDateString()}</time></p>
      <div className="model-actions">
        {item.draftId && !filesOpen && <button type="button" disabled={disabled} onClick={onFiles} aria-label={`Files for ${item.title}`}>Files</button>}
        {item.revision !== null && <button type="button" disabled={disabled} onClick={onHistory}
          aria-label={`History of ${item.title}`}>History</button>}
        {!item.draftId && item.revision !== null && <button type="button" disabled={disabled} onClick={onNewDraft}
          aria-label={`New draft for ${item.title}`}>New draft</button>}
        <button type="button" disabled={disabled} aria-label={`Favorite ${item.title}`} aria-pressed={item.favorite}
          onClick={onFavorite}>{item.favorite ? '★ Favorite' : '☆ Favorite'}</button>
        <button type="button" disabled={disabled} onClick={onOrganize} aria-label={`Organize ${item.title}`}>Organize</button>
        <button type="button" disabled={disabled} onClick={onEdit} aria-label={`Edit ${item.title}`}>Edit</button>
        <button type="button" disabled={disabled} onClick={onDelete} aria-label={`Delete ${item.title}`}>Delete</button>
      </div>
      {children}
    </article>
  )
}
