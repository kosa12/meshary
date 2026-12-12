import { describe, expect, test } from 'bun:test'
import { existsSync, readFileSync } from 'node:fs'
import { zipSync } from 'three/addons/libs/fflate.module.js'
import { parseMesh, plateMesh } from '../../../src/features/viewer/meshGeometry'
import { threeMfDescription } from '../../../src/features/viewer/threeMf'
import { MAX_SOURCE_TRIANGLES } from '../../../src/features/viewer/meshPreview'

const text = (value: string) => new TextEncoder().encode(value)
const png = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3])
const rels = (extra = '') => `<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Target="/3D/3dmodel.model" Id="rel0" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/>${extra}</Relationships>`

function vertices(points: number[][]) {
  return `<vertices>${points.map(([x, y, z]) => `<vertex x="${x}" y="${y}" z="${z}"/>`).join('')}</vertices>`
}
const cube = `<mesh>${vertices([[0, 0, 0], [10, 0, 0], [10, 20, 0], [0, 20, 5]])}
  <triangles><triangle v1="0" v2="1" v3="2"/><triangle v1="0" v2="2" v3="3"/></triangles></mesh>`

function model(body: string, attributes = 'unit="millimeter"', head = '') {
  return `<?xml version="1.0" encoding="UTF-8"?>
<model ${attributes} xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02" xmlns:p="http://schemas.microsoft.com/3dmanufacturing/production/2015/06">${head}${body}</model>`
}

function archive(files: Record<string, string | Uint8Array>) {
  const entries = Object.fromEntries(Object.entries(files).map(([name, value]) => [name, typeof value === 'string' ? text(value) : value]))
  const zipped = zipSync(entries)
  return zipped.buffer.slice(zipped.byteOffset, zipped.byteOffset + zipped.byteLength) as ArrayBuffer
}

const simple = (body = `<resources><object id="1" type="model">${cube}</object></resources><build><item objectid="1"/></build>`,
  attributes?: string, head?: string) => archive({ '_rels/.rels': rels(), '3D/3dmodel.model': model(body, attributes, head) })

describe('3MF previews', () => {
  test('reads colors from base materials, color groups and slicer filament colors', () => {
    const triangles = (extra: string) => `<triangles><triangle v1="0" v2="1" v3="2" ${extra}/><triangle v1="0" v2="2" v3="3"/></triangles>`
    const object = (attributes: string, extra: string) =>
      `<object id="1" type="model" ${attributes}><mesh>${vertices([[0, 0, 0], [10, 0, 0], [10, 20, 0], [0, 20, 5]])}${triangles(extra)}</mesh></object>`
    const build = '<build><item objectid="1"/></build>'

    const materials = '<basematerials id="5"><base name="red" displaycolor="#FF0000"/><base name="blue" displaycolor="#0000FFCC"/></basematerials>'
    const base = parseMesh('3mf', simple(`<resources>${materials}${object('pid="5" pindex="1"', 'pid="5" p1="0"')}</resources>${build}`))
    expect(Array.from(base.colors!.slice(0, 3))).toEqual([1, 0, 0])
    expect(Array.from(base.colors!.slice(9, 12))).toEqual([0, 0, 1])

    const group = '<m:colorgroup id="7"><m:color color="#FF0000"/><m:color color="#00FF00"/><m:color color="#0000FF"/></m:colorgroup>'
    const vertexColors = parseMesh('3mf', simple(`<resources>${group}${object('', 'pid="7" p1="0" p2="1" p3="2"')}</resources>${build}`))
    expect(Array.from(vertexColors.colors!.slice(0, 9))).toEqual([1, 0, 0, 0, 1, 0, 0, 0, 1])
    expect(Array.from(vertexColors.colors!.slice(9, 12))).toEqual([-1, -1, -1])

    const slicer = archive({
      '_rels/.rels': rels(),
      '3D/3dmodel.model': model(`<resources>${object('', '')}</resources>${build}`),
      'Metadata/project_settings.config': JSON.stringify({ filament_colour: ['#00FF00', '#FF0000'] }),
      'Metadata/model_settings.config': '<config><object id="1"><metadata key="extruder" value="2"/></object></config>',
    })
    expect(Array.from(parseMesh('3mf', slicer).colors!.slice(0, 3))).toEqual([1, 0, 0])
  })

  test('reads the designer and license, including the License name Bambu Studio and MakerWorld use', () => {
    const named = (head: string) => threeMfDescription(simple(undefined, undefined, head))
    expect(named('<metadata name="Designer">Ada</metadata><metadata name="LicenseTerms">CC-BY</metadata>')).toEqual({ designer: 'Ada', license: 'CC-BY' })
    expect(named('<metadata name="Designer">SD-3D</metadata><metadata name="License">Standard Digital File License</metadata>'))
      .toEqual({ designer: 'SD-3D', license: 'Standard Digital File License' })
    expect(named('<metadata name="License">A</metadata><metadata name="LicenseTerms">B</metadata>')?.license).toBe('B')
    expect(named('')).toEqual({ designer: null, license: null })
    expect(parseMesh('3mf', simple(undefined, undefined, '<metadata name="License">BY-NC-SA</metadata>')).threeMf?.license).toBe('BY-NC-SA')
    expect(threeMfDescription(new TextEncoder().encode('not a zip').buffer as ArrayBuffer)).toBeNull()
  })

  test('has no colors when the file defines none', () => {
    expect(parseMesh('3mf', simple()).colors).toBeUndefined()
  })

  test('reads geometry, millimeter dimensions and descriptive metadata', () => {
    const mesh = parseMesh('3mf', simple(undefined, undefined,
      '<metadata name="Title">Bracket &amp; clip</metadata><metadata name="Designer">Ada</metadata>' +
      '<metadata name="LicenseTerms">CC-BY</metadata><metadata name="Application">Slicer 1</metadata>'))
    expect(mesh.triangles).toBe(2)
    expect(mesh.unit).toBe('mm')
    expect(mesh.dimensions).toEqual([10, 20, 5])
    expect(mesh.threeMf).toMatchObject({
      title: 'Bracket & clip', designer: 'Ada', license: 'CC-BY', application: 'Slicer 1', objects: 1, thumbnail: null,
    })
  })

  test('reports missing metadata as null and converts declared units to millimeters', () => {
    const mesh = parseMesh('3mf', simple(undefined, 'unit="inch"'))
    expect(mesh.dimensions[0]).toBeCloseTo(254)
    expect(mesh.threeMf).toMatchObject({ title: null, designer: null, license: null, application: null })
  })

  test('applies build and component transforms in 3MF row-vector order', () => {
    const body = `<resources>
      <object id="1" type="model">${cube}</object>
      <object id="2" type="model"><components><component objectid="1" transform="1 0 0 0 1 0 0 0 1 100 0 0"/></components></object>
    </resources><build><item objectid="2" transform="2 0 0 0 2 0 0 0 2 0 7 0"/></build>`
    const mesh = parseMesh('3mf', simple(body))
    expect(mesh.dimensions).toEqual([20, 40, 10])
    expect(mesh.triangles).toBe(2)
  })

  test('follows production-extension components inside the archive and skips non-printable items', () => {
    const child = model(`<resources><object id="5" type="model">${cube}</object></resources>`)
    const root = model(`<resources><object id="1" type="model"><components><component p:path="/3D/Objects/part.model" objectid="5"/></components></object>
      <object id="2" type="support">${cube}</object></resources>
      <build><item objectid="1"/><item objectid="2"/><item objectid="1" printable="0"/></build>`)
    const mesh = parseMesh('3mf', archive({ '_rels/.rels': rels(), '3D/3dmodel.model': root, '3D/Objects/part.model': child }))
    expect(mesh.triangles).toBe(2)
    expect(mesh.threeMf?.objects).toBe(1)
  })

  test('groups a slicer project by plate, with each plate picture, and keeps items on no plate for all plates only', () => {
    // Object 1 twice (instances 0 and 1), object 2 once, object 3 on no plate; plate 2 is listed first in the file.
    const at = (x: number) => `transform="1 0 0 0 1 0 0 0 1 ${x} 0 0"`
    const body = `<resources><object id="1" type="model">${cube}</object><object id="2" type="model">${cube}</object><object id="3" type="model">${cube}</object></resources>
      <build><item objectid="1" ${at(0)}/><item objectid="2" ${at(300)}/><item objectid="1" ${at(600)}/><item objectid="3" ${at(900)}/></build>`
    const instance = (object: number, index: number) => `<model_instance><metadata key="object_id" value="${object}"/><metadata key="instance_id" value="${index}"/></model_instance>`
    const settings = `<config>
      <plate><metadata key="plater_id" value="2"/><metadata key="plater_name" value="Lids"/><metadata key="thumbnail_file" value="/Metadata/plate_2.png"/>${instance(2, 0)}${instance(1, 1)}</plate>
      <plate><metadata key="plater_id" value="1"/><metadata key="plater_name" value=""/>${instance(1, 0)}</plate>
      <plate><metadata key="plater_id" value="3"/></plate></config>`
    const mesh = parseMesh('3mf', archive({
      '_rels/.rels': rels(), '3D/3dmodel.model': model(body), 'Metadata/model_settings.config': settings,
      'Metadata/plate_2.png': png, 'Metadata/plate_1.png': text('not a png'),
    }))
    const plates = mesh.threeMf!.plates
    // The empty plate 3 is left out; the item on no plate is drawn after the plates.
    expect(plates.map(({ id, name, start, count, triangles }) => ({ id, name, start, count, triangles }))).toEqual([
      { id: 2, name: 'Lids', start: 0, count: 4, triangles: 4 },
      { id: 1, name: null, start: 4, count: 2, triangles: 2 },
    ])
    expect([...plates[0].image!]).toEqual([...png])
    expect(plates[1].image).toBeNull()
    expect(mesh.triangles).toBe(8)
    // A duplicated instance still belongs to the first plate that lists it.
    const duplicate = settings.replace('</plate></config>', instance(1, 0) + '</plate></config>')
    const repeated = archive({ '3D/3dmodel.model': model(body), 'Metadata/model_settings.config': duplicate })
    expect(parseMesh('3mf', repeated).threeMf!.plates.map((plate) => plate.id)).toEqual([2, 1])

    // Plate 2 holds the items at x = 300 and x = 600, so its triangles sit right of plate 1's at x = 0.
    const xs = (plate: number) => Array.from(mesh.positions.slice(plates[plate].start * 9, (plates[plate].start + plates[plate].count) * 9)).filter((_, i) => i % 3 === 0)
    expect(Math.min(...xs(0))).toBeGreaterThan(Math.max(...xs(1)))

    const original = mesh.positions.slice()
    const shown = plateMesh(mesh, plates[0])
    expect(mesh.positions).toEqual(original)
    expect(shown.dimensions.map((value) => Math.round(value * 1000) / 1000)).toEqual([310, 20, 5])
    expect(shown.triangles).toBe(4)
    expect(shown.positions.every((value) => Math.abs(value) <= 1)).toBe(true)
  })

  test('has no plates without a slicer project or with a single plate', () => {
    expect(parseMesh('3mf', simple()).threeMf!.plates).toEqual([])
    const one = archive({
      '_rels/.rels': rels(), '3D/3dmodel.model': model(`<resources><object id="1" type="model">${cube}</object></resources><build><item objectid="1"/></build>`),
      'Metadata/model_settings.config': '<config><plate><metadata key="plater_id" value="1"/><model_instance><metadata key="object_id" value="1"/></model_instance></plate></config>',
    })
    expect(parseMesh('3mf', one).threeMf!.plates).toEqual([])
  })

  test('reads metadata that Bambu Studio escaped twice as plain text', () => {
    const mesh = parseMesh('3mf', simple(undefined, undefined, '<metadata name="Title">Saturn V - DIY 10&amp;quot; rack</metadata>'))
    expect(mesh.threeMf!.title).toBe('Saturn V - DIY 10" rack')
  })

  test('exposes only a valid embedded PNG thumbnail', () => {
    const relationship = '<Relationship Target="/Metadata/thumbnail.png" Id="t" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/thumbnail"/>'
    const files = (thumbnail: Uint8Array) => archive({
      '_rels/.rels': rels(relationship), '3D/3dmodel.model': model(
        `<resources><object id="1">${cube}</object></resources><build><item objectid="1"/></build>`),
      'Metadata/thumbnail.png': thumbnail,
    })
    expect([...parseMesh('3mf', files(png)).threeMf!.thumbnail!]).toEqual([...png])
    expect(parseMesh('3mf', files(text('not a png at all'))).threeMf?.thumbnail).toBeNull()
  })

  test('rejects archives that are unreadable, empty or reference missing parts', () => {
    expect(() => parseMesh('3mf', text('plain text').buffer as ArrayBuffer)).toThrow('not a readable ZIP')
    expect(() => parseMesh('3mf', archive({ 'readme.txt': 'hi' }))).toThrow('missing from the archive')
    expect(() => parseMesh('3mf', simple('<resources/><build/>'))).toThrow('no printable triangle mesh')
    expect(() => parseMesh('3mf', simple('<resources/><build><item objectid="9"/></build>'))).toThrow('does not exist')
    expect(() => parseMesh('3mf', simple(undefined, 'unit="parsec"'))).toThrow('unsupported unit')
    const missing = `<resources><object id="1"><components><component objectid="1" p:path="/3D/none.model"/></components></object></resources><build><item objectid="1"/></build>`
    expect(() => parseMesh('3mf', simple(missing))).toThrow('missing from the archive')
  })

  test('rejects malformed geometry, traversal paths and recursive components', () => {
    const bad = (triangles: string) => simple(`<resources><object id="1"><mesh>${vertices([[0, 0, 0], [1, 0, 0], [0, 1, 0]])}<triangles>${triangles}</triangles></mesh></object></resources><build><item objectid="1"/></build>`)
    expect(() => parseMesh('3mf', bad('<triangle v1="0" v2="1" v3="3"/>'))).toThrow('outside its mesh')
    expect(() => parseMesh('3mf', simple(`<resources><object id="1">${cube.replace('x="10"', 'x="oops"')}</object></resources><build><item objectid="1"/></build>`)))
      .toThrow('invalid vertex')
    expect(() => parseMesh('3mf', simple(`<resources><object id="1">${cube.replace('y="20"', 'y="NaN"')}</object></resources><build><item objectid="1"/></build>`)))
      .toThrow('invalid vertex')
    expect(() => parseMesh('3mf', simple(`<resources><object id="1"><components><component objectid="1" p:path="/../escape.model"/></components></object></resources><build><item objectid="1"/></build>`)))
      .toThrow('outside its archive')
    expect(() => parseMesh('3mf', simple(`<resources><object id="1"><components><component objectid="1"/></components></object></resources><build><item objectid="1"/></build>`)))
      .toThrow('too deep')
  })

  test('refuses DOCTYPE and entity declarations instead of resolving them', () => {
    const attack = `<?xml version="1.0"?><!DOCTYPE model [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
<model unit="millimeter"><metadata name="Title">&xxe;</metadata><resources/><build/></model>`
    expect(() => parseMesh('3mf', archive({ '_rels/.rels': rels(), '3D/3dmodel.model': attack }))).toThrow('declaration')
  })

  test('bounds triangles after component expansion and archive entries', () => {
    const many = Array.from({ length: 20 }, () => '<component objectid="1"/>').join('')
    const fat = `<mesh>${vertices([[0, 0, 0], [1, 0, 0], [0, 1, 0]])}<triangles>${'<triangle v1="0" v2="1" v3="2"/>'.repeat(MAX_SOURCE_TRIANGLES / 10)}</triangles></mesh>`
    const body = `<resources><object id="1">${fat}</object><object id="2"><components>${many}</components></object></resources><build><item objectid="2"/></build>`
    expect(() => parseMesh('3mf', simple(body))).toThrow('2,000,000')
    const entries = Object.fromEntries(Array.from({ length: 2_001 }, (_, i) => [`extra/${i}.txt`, 'x']))
    expect(() => parseMesh('3mf', archive({ '_rels/.rels': rels(), '3D/3dmodel.model': model(''), ...entries }))).toThrow('too many entries')
  })

  test('limits decompressed model size regardless of compressed size', () => {
    const padding = `<!--${' '.repeat(33 * 1024 * 1024)}-->`
    expect(() => parseMesh('3mf', archive({ '_rels/.rels': rels(), '3D/3dmodel.model': model(padding) }))).toThrow('32 MiB')
  })

  describe('slicer metadata', () => {
    const body = '<resources><object id="1">' + cube + '</object></resources><build><item objectid="1"/></build>'
    const withConfig = (files: Record<string, string | Uint8Array>) =>
      archive({ '_rels/.rels': rels(), '3D/3dmodel.model': model(body), ...files })
    const settings = JSON.stringify({
      printer_settings_id: 'Bambu Lab A1 0.4 nozzle', print_settings_id: '0.20mm Standard', layer_height: '0.2',
      nozzle_diameter: ['0.4', '0.4'], filament_type: ['PLA', 'PETG', 'PLA', ''],
    })
    const sliced = `<config><header><header_item key="X" value="1"/></header>
      <plate><metadata key="prediction" value="4373"/><metadata key="weight" value="32.55"/>
      <filament id="1" type="PLA" used_g="32.55"/></plate></config>`

    test('reads printer, profile, filament and slice estimates', () => {
      const info = parseMesh('3mf', withConfig({
        'Metadata/project_settings.config': settings, 'Metadata/slice_info.config': sliced,
      })).threeMf!.slicer
      expect(info).toEqual({
        printer: 'Bambu Lab A1 0.4 nozzle', printProfile: '0.20mm Standard', layerHeight: 0.2, nozzle: '0.4',
        filaments: ['PLA', 'PETG'], printSeconds: 4373, weightGrams: 32.55,
      })
    })

    test('leaves everything unavailable without configuration or with unusable configuration', () => {
      expect(parseMesh('3mf', withConfig({})).threeMf!.slicer).toBeNull()
      const broken = parseMesh('3mf', withConfig({
        'Metadata/project_settings.config': '{not json', 'Metadata/slice_info.config': '<config><plate><metadata key="prediction" value="-5"/>',
      }))
      expect(broken.threeMf!.slicer).toBeNull()
      const nonObject = parseMesh('3mf', withConfig({ 'Metadata/project_settings.config': '["a"]' }))
      expect(nonObject.threeMf!.slicer).toBeNull()
    })

    test('ignores estimates outside plates and oversized configuration files', () => {
      const outside = '<config><metadata key="prediction" value="99"/></config>'
      expect(parseMesh('3mf', withConfig({ 'Metadata/slice_info.config': outside })).threeMf!.slicer).toBeNull()
      const huge = JSON.stringify({ printer_settings_id: 'x', padding: 'y'.repeat(5 * 1024 * 1024) })
      expect(parseMesh('3mf', withConfig({ 'Metadata/project_settings.config': huge })).threeMf!.slicer).toBeNull()
    })

    const bambu = '/opt/bambustudio-bin/resources/calib/pressure_advance/auto_pa_line_single.3mf'
    test.skipIf(!existsSync(bambu))('reads a real Bambu Studio project when installed', () => {
      const file = readFileSync(bambu)
      const mesh = parseMesh('3mf', file.buffer.slice(file.byteOffset, file.byteOffset + file.byteLength) as ArrayBuffer)
      expect(mesh.threeMf!.application).toStartWith('BambuStudio')
      expect(mesh.threeMf!.slicer).toMatchObject({ printer: 'Bambu Lab A1 0.4 nozzle', layerHeight: 0.2, printSeconds: null })
      expect(mesh.threeMf!.slicer!.filaments).toEqual(['PLA'])
    })
  })
})
