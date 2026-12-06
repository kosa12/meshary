import { api, requireSuccess } from '../../api/client'
import type { LabelKind, LabelSummary } from './types'

export async function fetchLabels(kind: LabelKind) {
  const response = await fetch(`${api}/${kind}`)
  await requireSuccess(response)
  return await response.json() as LabelSummary[]
}

export function nameForm(name: string) {
  const fields = new FormData()
  fields.set('name', name)
  return fields
}
