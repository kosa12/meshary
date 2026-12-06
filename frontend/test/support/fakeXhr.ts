/** A scriptable stand-in for XMLHttpRequest; tests decide how each upload ends. */
export class FakeXhr {
  static instances: FakeXhr[] = []
  static outcome: (xhr: FakeXhr) => void = (xhr) => xhr.finish(201)
  upload: { onprogress: ((event: { lengthComputable: boolean; loaded: number; total: number }) => void) | null } = { onprogress: null }
  onload: (() => void) | null = null
  onerror: (() => void) | null = null
  onabort: (() => void) | null = null
  onloadend: (() => void) | null = null
  status = 0
  response: { detail?: string } | null = null
  responseType = ''
  method = ''
  url = ''
  headers: Record<string, string> = {}
  body: FormData | null = null
  open(method: string, url: string) { this.method = method; this.url = url }
  setRequestHeader(name: string, value: string) { this.headers[name.toLowerCase()] = value }
  send(body: FormData) { this.body = body; FakeXhr.instances.push(this); queueMicrotask(() => FakeXhr.outcome(this)) }
  abort() { this.onabort?.(); this.onloadend?.() }
  finish(status: number, response: { detail?: string } | null = null) {
    this.status = status
    this.response = response
    this.onload?.()
    this.onloadend?.()
  }
}
