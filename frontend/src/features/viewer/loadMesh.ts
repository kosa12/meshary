import { checkPreviewSize, type MeshData, type MeshReply, type MeshRequest } from './meshPreview'

/**
 * Downloads and parses a model file in the mesh worker without showing it, resolving with the mesh.
 * Applies the same size limit and time limits as the interactive preview.
 */
export function loadMesh(request: MeshRequest, signal?: AbortSignal): Promise<MeshData> {
  return new Promise((resolve, reject) => {
    try {
      checkPreviewSize(request.sizeBytes)
      signal?.throwIfAborted()
    } catch (failure) {
      reject(failure)
      return
    }
    const worker = new Worker(new URL('./mesh.worker.ts', import.meta.url), { type: 'module' })
    let timer: ReturnType<typeof setTimeout>

    function settle(finish: () => void) {
      clearTimeout(timer)
      signal?.removeEventListener('abort', onAbort)
      worker.terminate()
      finish()
    }
    const fail = (message: string) => settle(() => reject(new Error(message)))
    const onAbort = () => settle(() => reject(signal?.reason ?? new Error('Loading was cancelled.')))

    signal?.addEventListener('abort', onAbort, { once: true })
    timer = setTimeout(() => fail('The file took too long to download.'), 60_000)
    worker.onmessage = ({ data }: MessageEvent<MeshReply>) => {
      if (data.type === 'parsing') {
        clearTimeout(timer)
        timer = setTimeout(() => fail('The mesh took too long to parse.'), request.format === 'step' ? 60_000 : 15_000)
      } else if (data.type === 'ready') {
        settle(() => resolve(data.mesh))
      } else {
        fail(data.message)
      }
    }
    worker.onerror = () => fail('The mesh worker could not load this file.')
    worker.postMessage(request)
  })
}
