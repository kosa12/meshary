/**
 * A readable model title from the first chosen file: the folder name when a folder was picked, otherwise the file name
 * without its extension, with separators (_ - .) turned into spaces and the first letter capitalised.
 */
export function titleFromFile(path: string) {
  const parts = path.split('/').filter(Boolean)
  const source = parts.length > 1 ? parts[0] : (parts[0] ?? '').replace(/\.[^./]+$/, '')
  const words = source.replace(/[_\-.]+/g, ' ').replace(/\s+/g, ' ').trim()
  return (words.charAt(0).toUpperCase() + words.slice(1)).slice(0, 120)
}
