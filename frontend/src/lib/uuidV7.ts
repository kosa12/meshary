// RFC 9562 version 7: 48-bit millisecond timestamp plus random bits. Ordering within one millisecond is not
// guaranteed here; the server never relies on client-chosen IDs for ordering. getRandomValues also works on local HTTP.
export function uuidV7(now = Date.now(), random: (bytes: Uint8Array<ArrayBuffer>) => Uint8Array = (bytes) => crypto.getRandomValues(bytes)) {
  const bytes = new Uint8Array(random(new Uint8Array(16)))
  for (let index = 0; index < 6; index++) bytes[index] = Math.floor(now / 2 ** (8 * (5 - index))) % 256
  bytes[6] = (bytes[6] & 15) | 0x70
  bytes[8] = (bytes[8] & 63) | 0x80
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join('-')
}
