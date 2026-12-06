import { mock } from 'bun:test'

export type Call = { method: string; path: string; query: URLSearchParams; body: string | null; headers: Record<string, string> }
export type Reply = Response | object | undefined
type Handler = (call: Call) => Reply | Promise<Reply>

export function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

export const problem = (status: number, detail: string) => json({ status, detail }, status)
export const empty = (status = 204) => new Response(null, { status })

/**
 * Replaces fetch with a router: the first handler that returns something answers.
 * Unmatched requests answer 500 so a forgotten stub fails a test loudly instead of hanging.
 */
export function installFetch(...routes: Array<[string, RegExp, Handler]>) {
  const calls: Call[] = []
  const fetchMock = mock(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input), 'http://localhost')
    const headers: Record<string, string> = {}
    new Headers(init?.headers).forEach((value, name) => { headers[name.toLowerCase()] = value })
    const body = init?.body == null ? null : init.body instanceof Blob ? `blob:${init.body.size}` : String(init.body)
    const call: Call = { method: (init?.method ?? 'GET').toUpperCase(), path: url.pathname, query: url.searchParams, body, headers }
    if (call.path === '/api/v1/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'token' })
    calls.push(call)
    for (const [method, pattern, handler] of routes) {
      if (method === call.method && pattern.test(call.path)) {
        const reply = await handler(call)
        if (reply !== undefined) return reply instanceof Response ? reply : json(reply)
      }
    }
    return problem(500, `Unstubbed request ${call.method} ${call.path}`)
  })
  globalThis.fetch = fetchMock as unknown as typeof fetch
  return calls
}

export const model = (overrides: Record<string, unknown> = {}) => ({
  id: 'm1', title: 'Gear', description: null, author: null, sourceUrl: null, license: null, updatedAt: 1,
  draftId: 'd1', thumbnailUpdatedAt: null, collections: [], tags: [], favorite: false, revision: null, ...overrides,
})

export const page = (items: unknown[], hasMore = false) => ({ items, hasMore })
