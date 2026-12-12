import { requireSuccess } from '../../api/client'
import { normalizeMesh, parseMesh } from './meshGeometry'
import { checkPreviewSize, type MeshReply, type MeshRequest } from './meshPreview'

async function download({ url, sizeBytes }: MeshRequest) {
  checkPreviewSize(sizeBytes)
  const response = await fetch(url)
  await requireSuccess(response)
  const reader = response.body?.getReader()
  if (!reader) throw new Error('The file has no response body.')
  const data = new Uint8Array(sizeBytes)
  let received = 0
  try {
    for (let chunk = await reader.read(); !chunk.done; chunk = await reader.read()) {
      if (chunk.value.length > data.length - received) throw new Error('The file size changed. Reload the file list and try again.')
      data.set(chunk.value, received)
      received += chunk.value.length
    }
  } finally {
    await reader.cancel().catch(() => undefined)
    reader.releaseLock()
  }
  if (received !== sizeBytes) throw new Error('The file download was incomplete.')
  return data.buffer
}

function reply(message: MeshReply, transfer: Transferable[] = []) {
  self.postMessage(message, { transfer })
}

self.onmessage = async (event: MessageEvent<MeshRequest>) => {
  try {
    const data = await download(event.data)
    reply({ type: 'parsing' })
    const { format } = event.data
    let mesh
    if (format === 'step') {
      checkPreviewSize(data.byteLength)
      // Loaded only for STEP files, so the 7 MB WASM runtime is never fetched for other formats.
      const [{ loadOcct }, { stepMesh }] = await Promise.all([import('./occtLoader'), import('./stepGeometry')])
      const step = stepMesh(await loadOcct(), data)
      mesh = normalizeMesh(step.positions, 'mm', undefined, step.colors, true)
    } else {
      mesh = parseMesh(format, data)
    }
    reply({ type: 'ready', mesh }, [mesh.positions.buffer, ...(mesh.colors ? [mesh.colors.buffer] : []), ...(mesh.threeMf?.thumbnail ? [mesh.threeMf.thumbnail.buffer] : []),
      ...(mesh.threeMf?.plates.flatMap((plate) => plate.image ? [plate.image.buffer] : []) ?? [])])
  } catch (failure) {
    reply({ type: 'failed', message: failure instanceof Error ? failure.message : 'The mesh could not be loaded.' })
  }
}
