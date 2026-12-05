export const api = '/api/v1'

export type AccountRole = 'ADMIN' | 'USER'

export type CurrentUser = { id: string; username: string; role: AccountRole }

export async function write(method: 'POST' | 'PUT' | 'DELETE', path: string, fields?: FormData) {
  const csrf = await fetch(`${api}/auth/csrf`)
  if (!csrf.ok) throw new Error('Could not start a secure request.')
  const { headerName, token } = await csrf.json() as { headerName: string; token: string }
  const body = fields ? new URLSearchParams(Array.from(fields, ([name, value]) => [name, String(value)])) : undefined
  return fetch(`${api}${path}`, { method, headers: { [headerName]: token }, body })
}

export async function requireSuccess(response: Response) {
  if (response.ok) return
  const problem = await response.json().catch(() => undefined) as { detail?: string } | undefined
  throw new Error(problem?.detail || 'The request failed. Try again.')
}
