import { unzipSync } from 'three/addons/libs/fflate.module.js'
import { MAX_SOURCE_TRIANGLES, TRIANGLE_LIMIT_MESSAGE, type SlicerInfo, type ThreeMfInfo } from './meshPreview'

// A 3MF file is a ZIP archive of XML parts. Everything here stays inside the archive: no part is fetched
// from a URL, no DOCTYPE or entity declaration is accepted, and archive names are never used as file paths.
const MAX_ENTRIES = 2_000
const MAX_MODEL_BYTES = 32 * 1024 * 1024
const MAX_TOTAL_BYTES = 64 * 1024 * 1024
const MAX_MODEL_PARTS = 64
const MAX_THUMBNAIL_BYTES = 1024 * 1024
const MAX_CONFIG_BYTES = 4 * 1024 * 1024
const PROJECT_SETTINGS = 'Metadata/project_settings.config'
const SLICE_INFO = 'Metadata/slice_info.config'
const MAX_DEPTH = 8
const MAX_VISITS = 200_000
const MAX_TEXT = 200

const UNIT_TO_MM: Record<string, number> = {
  micron: 0.001, millimeter: 1, centimeter: 10, inch: 25.4, foot: 304.8, meter: 1000,
}
const DEFAULT_ROOT = '3D/3dmodel.model'
const PNG_SIGNATURE = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]
const IDENTITY = [1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0]

type Matrix = number[]
type Tag = { name: string; attrs: Record<string, string>; closing: boolean }
type Component = { id: string; path: string | null; matrix: Matrix }
type ModelObject = { type: string; vertices: number[]; triangles: number[]; components: Component[] }
type BuildItem = Component & { printable: boolean }
type ModelPart = { unit: string; objects: Map<string, ModelObject>; items: BuildItem[]; metadata: Map<string, string> }

class ThreeMfError extends Error {}
const fail = (message: string) => new ThreeMfError(message)

const decoder = new TextDecoder('utf-8', { fatal: true })
const tagPattern = /<(\/?)([A-Za-z_][\w.:-]*)((?:\s+[A-Za-z_][\w.:-]*\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*\/?>/g
const attributePattern = /([A-Za-z_][\w.:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')/g
const entities: Record<string, string> = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" }

function decodeText(value: string) {
  return value.replace(/&(#x[0-9a-fA-F]+|#\d+|[a-z]+);/g, (whole, name: string) => {
    if (name[0] !== '#') return entities[name] ?? whole
    const code = name[1] === 'x' ? parseInt(name.slice(2), 16) : parseInt(name.slice(1), 10)
    return code > 0 && code <= 0x10ffff && !(code >= 0xd800 && code <= 0xdfff) ? String.fromCodePoint(code) : ''
  })
}

function readXml(bytes: Uint8Array) {
  let text: string
  try {
    text = decoder.decode(bytes)
  } catch {
    throw fail('The 3MF contains invalid XML text.')
  }
  if (/<!DOCTYPE|<!ENTITY/i.test(text)) throw fail('The 3MF uses an XML declaration that Meshary does not accept.')
  return text.replace(/<!--[\s\S]*?-->/g, '').replace(/<!\[CDATA\[[\s\S]*?\]\]>/g, '').replace(/<\?[\s\S]*?\?>/g, '')
}

function* tags(xml: string): Generator<Tag> {
  for (const [, slash, qualified, attributes] of xml.matchAll(tagPattern)) {
    const attrs: Record<string, string> = {}
    for (const [, key, double, single] of attributes.matchAll(attributePattern)) {
      attrs[key.slice(key.indexOf(':') + 1)] = decodeText(double ?? single)
    }
    yield { name: qualified.slice(qualified.indexOf(':') + 1), attrs, closing: slash === '/' }
  }
}

function number(value: string | undefined, label: string) {
  const parsed = Number(value)
  if (value === undefined || value.trim() === '' || !Number.isFinite(parsed)) throw fail(`The 3MF has an invalid ${label}.`)
  return parsed
}

function index(value: string | undefined, limit: number) {
  const parsed = Number(value)
  if (value === undefined || !Number.isInteger(parsed) || parsed < 0 || parsed >= limit) {
    throw fail('A 3MF triangle refers to a vertex outside its mesh.')
  }
  return parsed
}

function matrix(value: string | undefined): Matrix {
  if (value === undefined) return IDENTITY
  const values = value.trim().split(/\s+/).map(Number)
  if (values.length !== 12 || values.some((entry) => !Number.isFinite(entry))) throw fail('The 3MF has an invalid transform.')
  return values
}

// Applies `first`, then `second`, using the 3MF row-vector convention.
function combine(first: Matrix, second: Matrix): Matrix {
  return first.map((_, position) => {
    const row = Math.floor(position / 3)
    const column = position % 3
    return first[row * 3] * second[column] + first[row * 3 + 1] * second[3 + column] +
      first[row * 3 + 2] * second[6 + column] + (row === 3 ? second[9 + column] : 0)
  })
}

function parseModel(xml: string): ModelPart {
  const part: ModelPart = { unit: 'millimeter', objects: new Map(), items: [], metadata: new Map() }
  for (const [, attributes, value] of xml.matchAll(/<(?:[\w.-]+:)?metadata\b([^>]*[^/>])?>([\s\S]*?)<\/(?:[\w.-]+:)?metadata>/g)) {
    const name = /\bname\s*=\s*(?:"([^"]*)"|'([^']*)')/.exec(attributes ?? '')
    const key = name && decodeText(name[1] ?? name[2])
    if (key && !part.metadata.has(key)) part.metadata.set(key, decodeText(value).trim().slice(0, MAX_TEXT))
  }
  let current: { id: string; object: ModelObject } | null = null
  for (const { name, attrs, closing } of tags(xml)) {
    if (name === 'model' && !closing) {
      part.unit = attrs.unit ?? 'millimeter'
    } else if (name === 'object') {
      if (closing) {
        current = null
      } else if (attrs.id !== undefined) {
        const object: ModelObject = { type: attrs.type ?? 'model', vertices: [], triangles: [], components: [] }
        part.objects.set(attrs.id, object)
        current = { id: attrs.id, object }
      }
    } else if (closing) {
      continue
    } else if (name === 'vertex' && current) {
      current.object.vertices.push(number(attrs.x, 'vertex'), number(attrs.y, 'vertex'), number(attrs.z, 'vertex'))
    } else if (name === 'triangle' && current) {
      const count = current.object.vertices.length / 3
      current.object.triangles.push(index(attrs.v1, count), index(attrs.v2, count), index(attrs.v3, count))
    } else if (name === 'component' && current && attrs.objectid !== undefined) {
      current.object.components.push({ id: attrs.objectid, path: attrs.path ?? null, matrix: matrix(attrs.transform) })
    } else if (name === 'item' && attrs.objectid !== undefined) {
      part.items.push({
        id: attrs.objectid, path: attrs.path ?? null, matrix: matrix(attrs.transform), printable: attrs.printable !== '0',
      })
    }
  }
  return part
}

function archivePath(target: string) {
  const parts: string[] = []
  let decoded = target
  try {
    decoded = decodeURIComponent(target)
  } catch {
    // Keep the raw name when it is not percent-encoded.
  }
  for (const segment of decoded.replace(/\\/g, '/').split('/')) {
    if (segment === '..') throw fail('The 3MF refers to a part outside its archive.')
    if (segment !== '' && segment !== '.') parts.push(segment)
  }
  return parts.join('/')
}

function relationships(xml: string) {
  const targets = new Map<string, string>()
  for (const { name, attrs, closing } of tags(xml)) {
    if (name !== 'Relationship' || closing || !attrs.Type || !attrs.Target) continue
    const kind = attrs.Type.slice(attrs.Type.lastIndexOf('/') + 1)
    if (!targets.has(kind)) targets.set(kind, archivePath(attrs.Target))
  }
  return targets
}

function isPng(bytes: Uint8Array) {
  return bytes.length > PNG_SIGNATURE.length && PNG_SIGNATURE.every((value, position) => bytes[position] === value)
}

function reader(data: ArrayBuffer) {
  const names = new Set<string>()
  const bytes = new Uint8Array(data)
  return (wanted: (name: string, size: number) => boolean) => {
    let total = 0
    return unzipSync(bytes, {
      filter: ({ name, originalSize }) => {
        names.add(name)
        if (names.size > MAX_ENTRIES) throw fail('The 3MF archive has too many entries to preview.')
        if (!wanted(name, originalSize)) return false
        if ((total += originalSize) > MAX_TOTAL_BYTES) throw fail('The 3MF expands beyond the 64 MiB preview limit.')
        return true
      },
    })
  }
}

const text = (value: unknown) => (typeof value === 'string' && value.trim() !== '' ? value.trim().slice(0, MAX_TEXT) : null)

// Best-effort reader for the Bambu Studio / OrcaSlicer layout. Anything missing or malformed stays null.
function slicerInfo(settings: Uint8Array | undefined, sliceInfo: Uint8Array | undefined): SlicerInfo | null {
  const info: SlicerInfo = {
    printer: null, printProfile: null, layerHeight: null, nozzle: null, filaments: [], printSeconds: null, weightGrams: null,
  }
  if (settings) {
    try {
      const parsed: unknown = JSON.parse(decoder.decode(settings))
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        const values = parsed as Record<string, unknown>
        const layer = Number(values.layer_height)
        const nozzles = Array.isArray(values.nozzle_diameter) ? values.nozzle_diameter.map(text).filter((entry) => entry !== null) : []
        info.printer = text(values.printer_settings_id) ?? text(values.printer_model)
        info.printProfile = text(values.print_settings_id)
        info.layerHeight = Number.isFinite(layer) && layer > 0 ? layer : null
        info.nozzle = nozzles.length > 0 ? [...new Set(nozzles)].join(', ') : null
        if (Array.isArray(values.filament_type)) {
          info.filaments = [...new Set(values.filament_type.map(text).filter((entry) => entry !== null))].slice(0, 16)
        }
      }
    } catch {
      // A malformed or non-UTF-8 settings file only removes the optional details.
    }
  }
  if (sliceInfo) {
    try {
      let inPlate = false
      let seconds = 0
      let grams = 0
      for (const { name, attrs, closing } of tags(readXml(sliceInfo))) {
        if (name === 'plate') inPlate = !closing
        else if (inPlate && name === 'metadata' && !closing) {
          const value = Number(attrs.value)
          if (!Number.isFinite(value) || value < 0) continue
          if (attrs.key === 'prediction') seconds += value
          else if (attrs.key === 'weight') grams += value
        }
      }
      info.printSeconds = seconds > 0 ? seconds : null
      info.weightGrams = grams > 0 ? grams : null
    } catch {
      // Slice results are optional.
    }
  }
  const found = Object.values(info).some((value) => value !== null && !(Array.isArray(value) && value.length === 0))
  return found ? info : null
}

export type ThreeMf = { positions: Float32Array<ArrayBuffer>; info: ThreeMfInfo }

export function parseThreeMf(data: ArrayBuffer): ThreeMf {
  let archive: Record<string, Uint8Array>
  let relations: Map<string, string>
  const read = reader(data)
  try {
    const first = read((name, size) => {
      if (name !== '_rels/.rels') return false
      if (size > MAX_MODEL_BYTES) throw fail('The 3MF relationships are too large to preview.')
      return true
    })
    relations = first['_rels/.rels'] ? relationships(readXml(first['_rels/.rels'])) : new Map()
    const rootName = relations.get('3dmodel') ?? DEFAULT_ROOT
    const thumbnailName = relations.get('thumbnail')
    let models = 0
    archive = read((name, size) => {
      if (name === thumbnailName) return size > 0 && size <= MAX_THUMBNAIL_BYTES
      if (name === PROJECT_SETTINGS || name === SLICE_INFO) return size > 0 && size <= MAX_CONFIG_BYTES
      if (!name.toLowerCase().endsWith('.model')) return false
      if (size > MAX_MODEL_BYTES) throw fail('A 3MF model part exceeds the 32 MiB preview limit.')
      if (++models > MAX_MODEL_PARTS && name !== rootName) throw fail('The 3MF has too many model parts to preview.')
      return true
    })
  } catch (failure) {
    if (failure instanceof ThreeMfError) throw failure
    throw fail('The 3MF is not a readable ZIP archive.')
  }

  const rootName = relations.get('3dmodel') ?? DEFAULT_ROOT
  const parts = new Map<string, ModelPart>()
  const part = (name: string) => {
    let found = parts.get(name)
    if (!found) {
      const bytes = archive[name]
      if (!bytes) throw fail('The 3MF refers to a model part that is missing from the archive.')
      if (bytes.length > MAX_MODEL_BYTES) throw fail('A 3MF model part exceeds the 32 MiB preview limit.')
      parts.set(name, found = parseModel(readXml(bytes)))
    }
    return found
  }
  const root = part(rootName)
  const scale = UNIT_TO_MM[root.unit]
  if (scale === undefined) throw fail('The 3MF declares an unsupported unit.')

  // The same traversal first counts triangles, then writes them, so oversized instance trees fail before allocation.
  let triangles = 0
  let visits = 0
  let written = 0
  let objects = 0
  let output: Float32Array<ArrayBuffer> | null = null
  function walk(file: string, id: string, transform: Matrix, depth: number, top: boolean) {
    if (depth > MAX_DEPTH || ++visits > MAX_VISITS) throw fail('The 3MF component tree is too deep or too large to preview.')
    const object = part(file).objects.get(id)
    if (!object) throw fail('The 3MF refers to an object that does not exist.')
    if (top && object.type !== 'model' && object.type !== 'solidmodel') return
    if (object.triangles.length > 0) {
      const count = object.triangles.length / 3
      if (triangles + count > MAX_SOURCE_TRIANGLES) throw fail(TRIANGLE_LIMIT_MESSAGE)
      if (output) {
        for (const vertex of object.triangles) {
          const x = object.vertices[vertex * 3]
          const y = object.vertices[vertex * 3 + 1]
          const z = object.vertices[vertex * 3 + 2]
          output[written++] = (x * transform[0] + y * transform[3] + z * transform[6] + transform[9]) * scale
          output[written++] = (x * transform[1] + y * transform[4] + z * transform[7] + transform[10]) * scale
          output[written++] = (x * transform[2] + y * transform[5] + z * transform[8] + transform[11]) * scale
        }
      }
      triangles += count
    }
    for (const component of object.components) {
      const target = component.path === null ? file : archivePath(component.path)
      walk(target, component.id, combine(component.matrix, transform), depth + 1, false)
    }
  }

  const items = root.items.filter((item) => item.printable)
  const traverse = () => {
    triangles = 0
    visits = 0
    objects = 0
    for (const item of items) {
      const before = triangles
      walk(item.path === null ? rootName : archivePath(item.path), item.id, item.matrix, 0, true)
      if (triangles > before) objects++
    }
  }
  traverse()
  if (triangles === 0) throw fail('The 3MF contains no printable triangle mesh to preview.')
  output = new Float32Array(triangles * 9)
  written = 0
  traverse()

  const thumbnailName = relations.get('thumbnail')
  const embedded = thumbnailName ? archive[thumbnailName] : undefined
  return {
    positions: output,
    info: {
      application: root.metadata.get('Application') ?? null,
      title: root.metadata.get('Title') ?? null,
      designer: root.metadata.get('Designer') ?? null,
      license: root.metadata.get('LicenseTerms') ?? null,
      objects,
      slicer: slicerInfo(archive[PROJECT_SETTINGS], archive[SLICE_INFO]),
      thumbnail: embedded && isPng(embedded) ? new Uint8Array(embedded) : null,
    },
  }
}
