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
const MODEL_SETTINGS = 'Metadata/model_settings.config'
const SLICE_INFO = 'Metadata/slice_info.config'
const MAX_DEPTH = 8
const MAX_VISITS = 200_000
const MAX_TEXT = 200

const UNIT_TO_MM: Record<string, number> = {
  micron: 0.001, millimeter: 1, centimeter: 10, inch: 25.4, foot: 304.8, meter: 1000,
}
const DEFAULT_ROOT = '3D/3dmodel.model'
const PNG_SIGNATURE = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]
const PLATE_IMAGE = /^Metadata\/plate_\d+\.png$/
const IDENTITY = [1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0]

type Matrix = number[]
type Tag = { name: string; attrs: Record<string, string>; closing: boolean }
type Component = { id: string; path: string | null; matrix: Matrix }
// Colors are packed 0xRRGGBB, -1 for none. `colors` has one entry per triangle corner, and may stop short of `triangles`.
type ColorGroup = { base: boolean; colors: number[] }
type ModelObject = { type: string; vertices: number[]; triangles: number[]; components: Component[]; colors: number[]; color: number }
type BuildItem = Component & { printable: boolean }
type ModelPart = { unit: string; objects: Map<string, ModelObject>; items: BuildItem[]; metadata: Map<string, string>; groups: Map<string, ColorGroup> }

class ThreeMfError extends Error {}
const fail = (message: string) => new ThreeMfError(message)

const decoder = new TextDecoder('utf-8', { fatal: true })
const entities: Record<string, string> = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" }

function decodeText(value: string) {
  if (!value.includes('&')) return value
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
  const tagPattern = /<(\/?)([A-Za-z_][\w.:-]*)((?:\s+[A-Za-z_][\w.:-]*\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*\/?>/g
  const attributePattern = /([A-Za-z_][\w.:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')/g
  let tag, field
  while ((tag = tagPattern.exec(xml))) {
    const [, slash, qualified, attributes] = tag
    const attrs: Record<string, string> = {}
    while ((field = attributePattern.exec(attributes))) {
      const [, key, double, single] = field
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

function hexColor(value: string | undefined) {
  const match = /^#([0-9a-fA-F]{6})(?:[0-9a-fA-F]{2})?$/.exec(value?.trim() ?? '')
  return match ? parseInt(match[1], 16) : -1
}

function readMetadata(xml: string) {
  const metadata = new Map<string, string>()
  for (const [, attributes, value] of xml.matchAll(/<(?:[\w.-]+:)?metadata\b([^>]*[^/>])?>([\s\S]*?)<\/(?:[\w.-]+:)?metadata>/g)) {
    const name = /\bname\s*=\s*(?:"([^"]*)"|'([^']*)')/.exec(attributes ?? '')
    const key = name && decodeText(name[1] ?? name[2])
    // Bambu Studio escapes metadata twice (10&amp;quot;), so a second pass turns what is left into text.
    if (key && !metadata.has(key)) metadata.set(key, decodeText(decodeText(value)).trim().slice(0, MAX_TEXT))
  }
  return metadata
}

// The standard calls it LicenseTerms; Bambu Studio and MakerWorld write License.
const licenseOf = (metadata: Map<string, string>) => metadata.get('LicenseTerms') ?? metadata.get('License') ?? null

function parseModel(xml: string): ModelPart {
  const part: ModelPart = { unit: 'millimeter', objects: new Map(), items: [], metadata: new Map(), groups: new Map() }
  let group: ColorGroup | null = null
  part.metadata = readMetadata(xml)
  let current: { id: string; object: ModelObject } | null = null
  for (const { name, attrs, closing } of tags(xml)) {
    if (name === 'model' && !closing) {
      part.unit = attrs.unit ?? 'millimeter'
    } else if (name === 'basematerials' || name === 'colorgroup') {
      // Groups are read as they appear, so a group must come before the objects that use it (as writers do).
      group = closing || attrs.id === undefined ? null : { base: name === 'basematerials', colors: [] }
      if (group) part.groups.set(attrs.id, group)
    } else if (name === 'object') {
      if (closing) {
        current = null
      } else if (attrs.id !== undefined) {
        const own = attrs.pid === undefined ? undefined : part.groups.get(attrs.pid)
        const object: ModelObject = {
          type: attrs.type ?? 'model', vertices: [], triangles: [], components: [], colors: [],
          color: own?.colors[Number(attrs.pindex ?? 0)] ?? -1,
        }
        part.objects.set(attrs.id, object)
        current = { id: attrs.id, object }
      }
    } else if (closing) {
      continue
    } else if (name === 'vertex' && current) {
      current.object.vertices.push(number(attrs.x, 'vertex'), number(attrs.y, 'vertex'), number(attrs.z, 'vertex'))
    } else if ((name === 'base' || name === 'color') && group) {
      group.colors.push(hexColor(attrs.displaycolor ?? attrs.color))
    } else if (name === 'triangle' && current) {
      const count = current.object.vertices.length / 3
      const object = current.object
      object.triangles.push(index(attrs.v1, count), index(attrs.v2, count), index(attrs.v3, count))
      const used = attrs.pid === undefined ? undefined : part.groups.get(attrs.pid)
      if (used && attrs.p1 !== undefined) {
        const at = (key: string | undefined) => used.colors[Number(key ?? attrs.p1)] ?? -1
        while (object.colors.length < object.triangles.length - 3) object.colors.push(-1)
        object.colors.push(at(attrs.p1), used.base ? at(attrs.p1) : at(attrs.p2), used.base ? at(attrs.p1) : at(attrs.p3))
      }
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

// Bambu Studio and OrcaSlicer keep no colors in the model; each object or part names an extruder, and the project
// settings list a color per filament. Painted (multi-color) triangles are not read.
type Extruders = Map<string, { extruder: number; parts: Map<string, number> }>

function extruders(settings: Uint8Array | undefined): Extruders {
  const result: Extruders = new Map()
  if (!settings) return result
  try {
    let object: { extruder: number; parts: Map<string, number> } | null = null
    let part: string | null = null
    for (const { name, attrs, closing } of tags(readXml(settings))) {
      if (name === 'object' && attrs.id !== undefined && !closing) result.set(attrs.id, object = { extruder: 0, parts: new Map() })
      else if (name === 'object') object = null
      else if (name === 'part') part = closing ? null : attrs.id ?? null
      else if (name === 'metadata' && !closing && object && attrs.key === 'extruder') {
        const value = Number(attrs.value)
        if (Number.isInteger(value) && value > 0) part === null ? (object.extruder = value) : object.parts.set(part, value)
      }
    }
  } catch {
    // Without readable settings the model simply has no colors.
  }
  return result
}

function filamentColors(settings: Uint8Array | undefined) {
  if (!settings) return []
  try {
    const parsed: unknown = JSON.parse(decoder.decode(settings))
    const list = parsed && typeof parsed === 'object' ? (parsed as Record<string, unknown>).filament_colour : null
    return Array.isArray(list) ? list.map((entry) => hexColor(typeof entry === 'string' ? entry : undefined)) : []
  } catch {
    return []
  }
}

type PlateSetting = { id: number; name: string | null; image: string | null; instances: Set<string> }

/** The plates of a Bambu Studio or Orca Slicer project, and which object instances sit on each. */
function plateSettings(settings: Uint8Array | undefined): PlateSetting[] {
  const result: PlateSetting[] = []
  if (!settings) return result
  try {
    let plate: PlateSetting | null = null
    let instance: { object?: string; index?: string } | null = null
    for (const { name, attrs, closing } of tags(readXml(settings))) {
      if (name === 'plate') {
        plate = closing ? null : { id: result.length + 1, name: null, image: null, instances: new Set() }
        if (plate) result.push(plate)
      } else if (name === 'model_instance') {
        if (closing && plate && instance?.object !== undefined) plate.instances.add(`${instance.object}:${instance.index ?? '0'}`)
        instance = closing ? null : {}
      } else if (name === 'metadata' && !closing && plate) {
        const value = attrs.value ?? ''
        if (instance && attrs.key === 'object_id') instance.object = value
        else if (instance && attrs.key === 'instance_id') instance.index = value
        else if (!instance && attrs.key === 'plater_id' && Number.isInteger(Number(value)) && Number(value) > 0) plate.id = Number(value)
        else if (!instance && attrs.key === 'plater_name') plate.name = text(value)
        else if (!instance && attrs.key === 'thumbnail_file') plate.image = value.replace(/^\//, '')
      }
    }
  } catch {
    return []
  }
  return result
}

export type ThreeMf = { positions: Float32Array<ArrayBuffer>; colors?: Float32Array<ArrayBuffer>; info: ThreeMfInfo }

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
      if (name === PROJECT_SETTINGS || name === SLICE_INFO || name === MODEL_SETTINGS) return size > 0 && size <= MAX_CONFIG_BYTES
      if (PLATE_IMAGE.test(name)) return size > 0 && size <= MAX_THUMBNAIL_BYTES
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

  const perExtruder = extruders(archive[MODEL_SETTINGS])
  const filaments = filamentColors(archive[PROJECT_SETTINGS])
  const extruderColor = (extruder: number | undefined) => (extruder === undefined ? -1 : filaments[extruder - 1] ?? -1)

  // The same traversal first counts triangles, then writes them, so oversized instance trees fail before allocation.
  let triangles = 0
  let visits = 0
  let written = 0
  let objects = 0
  let output: Float32Array<ArrayBuffer> | null = null
  let colorOutput: Float32Array<ArrayBuffer> | null = null
  let colored = false
  function walk(file: string, id: string, transform: Matrix, depth: number, top: boolean, inherited: number) {
    if (depth > MAX_DEPTH || ++visits > MAX_VISITS) throw fail('The 3MF component tree is too deep or too large to preview.')
    const object = part(file).objects.get(id)
    if (!object) throw fail('The 3MF refers to an object that does not exist.')
    if (top && object.type !== 'model' && object.type !== 'solidmodel') return
    const own = top ? extruderColor(perExtruder.get(id)?.extruder) : inherited
    const color = object.color >= 0 ? object.color : own
    if (object.triangles.length > 0) {
      const count = object.triangles.length / 3
      if (triangles + count > MAX_SOURCE_TRIANGLES) throw fail(TRIANGLE_LIMIT_MESSAGE)
      if (!output && (color >= 0 || object.colors.some((entry) => entry >= 0))) colored = true
      if (output) {
        const colorAt = written
        for (const vertex of object.triangles) {
          const x = object.vertices[vertex * 3]
          const y = object.vertices[vertex * 3 + 1]
          const z = object.vertices[vertex * 3 + 2]
          output[written++] = (x * transform[0] + y * transform[3] + z * transform[6] + transform[9]) * scale
          output[written++] = (x * transform[1] + y * transform[4] + z * transform[7] + transform[10]) * scale
          output[written++] = (x * transform[2] + y * transform[5] + z * transform[8] + transform[11]) * scale
        }
        if (colorOutput) {
          for (let corner = 0; corner < object.triangles.length; corner++) {
            const packed = object.colors[corner] !== undefined && object.colors[corner] >= 0 ? object.colors[corner] : color
            const at = colorAt + corner * 3
            colorOutput[at] = packed < 0 ? -1 : ((packed >> 16) & 255) / 255
            colorOutput[at + 1] = packed < 0 ? -1 : ((packed >> 8) & 255) / 255
            colorOutput[at + 2] = packed < 0 ? -1 : (packed & 255) / 255
          }
        }
      }
      triangles += count
    }
    for (const component of object.components) {
      const target = component.path === null ? file : archivePath(component.path)
      const part = top ? perExtruder.get(id)?.parts.get(component.id) : undefined
      walk(target, component.id, combine(component.matrix, transform), depth + 1, false, part === undefined ? color : extruderColor(part))
    }
  }

  // Items are written plate by plate, so each plate is one run of triangles; items on no plate come last.
  const settings = plateSettings(archive[MODEL_SETTINGS])
  const plateByInstance = new Map<string, number>()
  settings.forEach(({ instances }, plate) => {
    for (const key of instances) if (!plateByInstance.has(key)) plateByInstance.set(key, plate)
  })
  const seen = new Map<string, number>()
  const placed = root.items.map((item) => {
    const instance = seen.get(item.id) ?? 0
    seen.set(item.id, instance + 1)
    return { item, plate: plateByInstance.get(`${item.id}:${instance}`) ?? settings.length }
  }).filter(({ item }) => item.printable).sort((first, second) => first.plate - second.plate)
  const ranges = settings.map(() => ({ start: 0, count: 0 }))
  const traverse = () => {
    triangles = 0
    visits = 0
    objects = 0
    for (const { item, plate } of placed) {
      const before = triangles
      walk(item.path === null ? rootName : archivePath(item.path), item.id, item.matrix, 0, true, -1)
      if (triangles > before) objects++
      const range = ranges[plate]
      if (range) {
        if (range.count === 0) range.start = before
        range.count += triangles - before
      }
    }
  }
  traverse()
  if (triangles === 0) throw fail('The 3MF contains no printable triangle mesh to preview.')
  for (const range of ranges) range.count = 0
  output = new Float32Array(triangles * 9)
  if (colored) colorOutput = new Float32Array(triangles * 9).fill(-1)
  written = 0
  traverse()

  const thumbnailName = relations.get('thumbnail')
  const embedded = thumbnailName ? archive[thumbnailName] : undefined
  const plates = settings.flatMap((setting, at) => {
    const { start, count } = ranges[at]
    const image = archive[setting.image && PLATE_IMAGE.test(setting.image) ? setting.image : `Metadata/plate_${setting.id}.png`]
    return count === 0 ? [] : [{ id: setting.id, name: setting.name, image: image && isPng(image) ? new Uint8Array(image) : null, start, count, triangles: count }]
  })
  return {
    positions: output,
    colors: colorOutput ?? undefined,
    info: {
      application: root.metadata.get('Application') ?? null,
      title: root.metadata.get('Title') ?? null,
      designer: root.metadata.get('Designer') ?? null,
      license: licenseOf(root.metadata),
      objects,
      slicer: slicerInfo(archive[PROJECT_SETTINGS], archive[SLICE_INFO]),
      thumbnail: embedded && isPng(embedded) ? new Uint8Array(embedded) : null,
      plates: plates.length > 1 ? plates : [],
    },
  }
}

/** Just the designer and license of a 3MF, without reading its geometry; null when the file cannot be read. */
export function threeMfDescription(data: ArrayBuffer): { designer: string | null; license: string | null } | null {
  try {
    const read = reader(data)
    const first = read((name, size) => name === '_rels/.rels' && size <= MAX_MODEL_BYTES)
    const rootName = (first['_rels/.rels'] ? relationships(readXml(first['_rels/.rels'])) : new Map<string, string>()).get('3dmodel') ?? DEFAULT_ROOT
    const root = read((name, size) => name === rootName && size <= MAX_MODEL_BYTES)[rootName]
    if (!root) return null
    const metadata = readMetadata(readXml(root))
    return { designer: metadata.get('Designer') || null, license: licenseOf(metadata) || null }
  } catch {
    return null
  }
}
