import type { DraftFile } from '../files/types'

export type Change = {
  path: string
  before?: DraftFile
  after?: DraftFile
  status: 'Added' | 'Modified' | 'Removed' | 'Unchanged'
}

export function changes(before: DraftFile[], after: DraftFile[]): Change[] {
  const prior = new Map(before.map(file => [file.path, file]))
  const rows = after.map((file): Change => {
    const old = prior.get(file.path)
    prior.delete(file.path)
    return { path: file.path, before: old, after: file,
      status: !old ? 'Added' : old.sha256 === file.sha256 ? 'Unchanged' : 'Modified' }
  })
  for (const [path, file] of prior) rows.push({ path, before: file, status: 'Removed' })
  return rows
}
