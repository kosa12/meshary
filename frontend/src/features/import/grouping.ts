import { uuidV7 } from '../../lib/uuidV7'

export type GroupMode = 'folder' | 'file'

export type ImportFile = { file: File; path: string }

export type PlannedFile = { id: string; file: File; path: string; supported: boolean }

export type PlannedGroup = {
  /** Stable for the whole import so retries reach the same model on the server. */
  key: string
  title: string
  files: PlannedFile[]
}

export const MAX_FILES = 2000
export const MAX_TITLE = 120

// Mirrors the server's accepted extensions; the server remains the authority and rejects anything else.
const supportedExtensions = new Set(['stl', 'obj', 'step', 'stp', '3mf', 'pdf', 'txt', 'md', 'png', 'jpg', 'jpeg', 'webp'])

export function isSupported(path: string) {
  const name = path.slice(path.lastIndexOf('/') + 1)
  const dot = name.lastIndexOf('.')
  return dot > 0 && supportedExtensions.has(name.slice(dot + 1).toLowerCase())
}

export function readFiles(list: FileList | File[]): ImportFile[] {
  return Array.from(list, (file) => ({ file, path: file.webkitRelativePath || file.name }))
}

function title(text: string) {
  const cleaned = text.trim().replace(/\s+/g, ' ')
  return (cleaned || 'Untitled model').slice(0, MAX_TITLE)
}

function stem(name: string) {
  const dot = name.lastIndexOf('.')
  return dot > 0 ? name.slice(0, dot) : name
}

function planned({ file, path }: ImportFile): PlannedFile {
  return { id: uuidV7(), file, path, supported: isSupported(path) }
}

function group(name: string, files: ImportFile[]): PlannedGroup {
  return { key: uuidV7(), title: title(name), files: files.map(planned) }
}

/**
 * Turns the chosen files into models. In folder mode each first-level folder becomes one model keeping its
 * subfolders; picking a folder that has no subfolders makes that folder one model; loose files are a model each.
 * In file mode every file is its own model. Groups without any supported file are dropped.
 */
export function planImport(files: ImportFile[], mode: GroupMode): PlannedGroup[] {
  const groups = mode === 'file' ? byFile(files) : byFolder(files)
  return groups.filter((entry) => entry.files.some((file) => file.supported))
}

function byFile(files: ImportFile[]) {
  return files.map(({ file, path }) => {
    const name = path.slice(path.lastIndexOf('/') + 1)
    return group(stem(name), [{ file, path: name }])
  })
}

function byFolder(files: ImportFile[]) {
  const root = commonRoot(files)
  const relative = files.map(({ file, path }) => ({ file, path: root ? path.slice(root.length + 1) : path }))
  const folders = new Map<string, ImportFile[]>()
  const loose: ImportFile[] = []
  for (const entry of relative) {
    const slash = entry.path.indexOf('/')
    if (slash < 0) {
      loose.push(entry)
    } else {
      const name = entry.path.slice(0, slash)
      folders.set(name, [...(folders.get(name) ?? []), { file: entry.file, path: entry.path.slice(slash + 1) }])
    }
  }
  if (root && folders.size === 0) return [group(root, loose)]
  return [
    ...[...folders].map(([name, entries]) => group(name, entries)),
    ...loose.map((entry) => group(stem(entry.path), [entry])),
  ]
}

/** The single top-level folder shared by every file, as when one directory was chosen in the picker. */
function commonRoot(files: ImportFile[]) {
  if (files.length === 0 || files.some((entry) => !entry.path.includes('/'))) return ''
  const first = files[0].path.slice(0, files[0].path.indexOf('/'))
  return files.every((entry) => entry.path.startsWith(`${first}/`)) ? first : ''
}
