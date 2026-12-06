import { describe, expect, test } from 'bun:test'
import { isSupported, MAX_TITLE, planImport, readFiles, type ImportFile } from '../../../src/features/import/grouping'

const entry = (path: string): ImportFile => ({ file: new File(['x'], path.slice(path.lastIndexOf('/') + 1)), path })
const files = (...paths: string[]) => paths.map(entry)
const summary = (groups: ReturnType<typeof planImport>) => groups.map((group) => [group.title, group.files.map((file) => file.path)])

describe('isSupported', () => {
  test('accepts the supported extensions in any case and rejects the rest', () => {
    for (const path of ['a.stl', 'A.STL', 'x/y.obj', 'a.step', 'a.STP', 'a.3mf', 'a.pdf', 'a.txt', 'a.md', 'a.png', 'a.jpg', 'a.jpeg', 'a.webp']) {
      expect(isSupported(path)).toBe(true)
    }
    for (const path of ['a.exe', 'a.gcode', 'noextension', '.stl', 'folder.stl/readme', 'a.stl.bak', '']) expect(isSupported(path)).toBe(false)
  })
})

describe('readFiles', () => {
  test('uses the relative path of a picked folder, and the name for loose files', () => {
    const folderFile = new File(['x'], 'a.stl')
    Object.defineProperty(folderFile, 'webkitRelativePath', { value: 'Library/A/a.stl' })
    expect(readFiles([folderFile, new File(['x'], 'b.stl')]).map((item) => item.path)).toEqual(['Library/A/a.stl', 'b.stl'])
  })
})

describe('planImport by folder', () => {
  test('makes each first-level folder of the picked directory one model and keeps its subfolders', () => {
    const groups = planImport(files('Library/Arm/arm.stl', 'Library/Arm/docs/notes.txt', 'Library/Gear/gear.step', 'Library/readme.md'), 'folder')
    expect(summary(groups)).toEqual([
      ['Arm', ['arm.stl', 'docs/notes.txt']],
      ['Gear', ['gear.step']],
      ['readme', ['readme.md']],
    ])
  })

  test('turns a picked folder without subfolders into a single model named after it', () => {
    expect(summary(planImport(files('Benchy/hull.stl', 'Benchy/cabin.stl', 'Benchy/photo.png'), 'folder')))
      .toEqual([['Benchy', ['hull.stl', 'cabin.stl', 'photo.png']]])
  })

  test('makes each loose file its own model', () => {
    expect(summary(planImport(files('gear.stl', 'hinge.obj'), 'folder'))).toEqual([['gear', ['gear.stl']], ['hinge', ['hinge.obj']]])
  })

  test('does not strip a prefix that the files do not all share', () => {
    expect(summary(planImport(files('A/x.stl', 'B/y.stl'), 'folder'))).toEqual([['A', ['x.stl']], ['B', ['y.stl']]])
  })

  test('drops groups with nothing supported and flags unsupported files inside kept groups', () => {
    const groups = planImport(files('Lib/Junk/a.exe', 'Lib/Junk/b.gcode', 'Lib/Mixed/m.stl', 'Lib/Mixed/m.exe'), 'folder')
    expect(groups.map((group) => group.title)).toEqual(['Mixed'])
    expect(groups[0].files.map((file) => [file.path, file.supported])).toEqual([['m.stl', true], ['m.exe', false]])
  })
})

describe('planImport by file', () => {
  test('makes every file a model titled by its name without folders or extension', () => {
    expect(summary(planImport(files('Lib/A/arm.v2.stl', 'Lib/B/gear.step', 'Lib/B/skip.exe'), 'file')))
      .toEqual([['arm.v2', ['arm.v2.stl']], ['gear', ['gear.step']]])
  })
})

describe('planned groups', () => {
  test('give every group and file a unique stable identifier', () => {
    const groups = planImport(files('L/A/a.stl', 'L/A/b.stl', 'L/B/c.stl'), 'folder')
    const ids = groups.flatMap((group) => [group.key, ...group.files.map((file) => file.id)])
    expect(new Set(ids).size).toBe(ids.length)
    expect(ids.every((id) => /^[0-9a-f-]{36}$/.test(id))).toBe(true)
  })

  test('normalize titles: collapse spaces, cap the length and never be empty', () => {
    const long = 'x'.repeat(300)
    const groups = planImport(files(`L/  Spaced   out  /a.stl`, `L/${long}/b.stl`, 'L/ /c.stl'), 'folder')
    expect(groups[0].title).toBe('Spaced out')
    expect(groups[1].title).toHaveLength(MAX_TITLE)
    expect(groups[2].title).toBe('Untitled model')
  })

  test('an empty selection plans nothing', () => {
    expect(planImport([], 'folder')).toEqual([])
    expect(planImport([], 'file')).toEqual([])
  })
})
