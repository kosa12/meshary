import { csrfHeader } from '../../api/client'
import type { PendingFile } from './types'

export async function upload(base: string, item: PendingFile, signal: AbortSignal, progress: (percent: number) => void) {
  const headers = await csrfHeader(signal)
  signal.throwIfAborted()
  await new Promise<void>((resolve, reject) => {
    const request = new XMLHttpRequest()
    request.upload.onprogress = (event) => {
      if (event.lengthComputable) progress(Math.floor(event.loaded * 100 / event.total))
    }
    request.onload = () => {
      if (request.status >= 200 && request.status < 300) resolve()
      else reject(new Error(request.response?.detail || 'Upload failed. Try again.'))
    }
    request.onerror = () => reject(new Error('The upload connection was interrupted. Try again.'))
    request.onabort = () => reject(signal.reason)
    const cancel = () => request.abort()
    request.onloadend = () => signal.removeEventListener('abort', cancel)
    request.open('PUT', `${base}/${item.id}`)
    request.responseType = 'json'
    for (const [name, value] of Object.entries(headers)) request.setRequestHeader(name, value)
    request.setRequestHeader('X-Meshary-Path', encodeURIComponent(item.path))
    if (item.replaces) request.setRequestHeader('X-Meshary-Replaces', item.replaces)
    const body = new FormData()
    body.append('file', item.file, 'upload')
    signal.addEventListener('abort', cancel, { once: true })
    request.send(body)
  })
}
