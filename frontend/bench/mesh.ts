// Run with bun bench/mesh.ts. Compare medians on the same machine and check the output hashes.
import assert from 'node:assert/strict'
import { zipSync } from 'three/addons/libs/fflate.module.js'
import { normalizeMesh, parseMesh } from '../src/features/viewer/meshGeometry'

function measure(label: string, run: () => ReturnType<typeof parseMesh>, samples = 11) {
  const reference = run()
  const hash = Bun.hash(reference.positions)
  const times = []
  for (let i = 0; i < samples; i++) {
    const start = performance.now()
    const result = run()
    times.push(performance.now() - start)
    assert.equal(Bun.hash(result.positions), hash)
  }
  console.log(label, times.sort((a, b) => a - b)[Math.floor(samples / 2)].toFixed(2), 'ms', hash)
  return reference
}

const width = 250, height = 200
const triangles = width * height * 2
const binary = new DataView(new ArrayBuffer(84 + triangles * 50))
binary.setUint32(80, triangles, true)
const points: number[][] = [], lines: string[] = [], xml: string[] = []
for (let y = 0; y <= height; y++) for (let x = 0; x <= width; x++) {
  const z = (x + y) % 11
  points.push([x, y, z])
  lines.push(`v ${x} ${y} ${z}`)
  xml.push(`<vertex x="${x}" y="${y}" z="${z}"/>`)
}
xml.push('</vertices><triangles>')
let offset = 84
for (let y = 0; y < height; y++) for (let x = 0; x < width; x++) {
  const a = y * (width + 1) + x, b = a + width + 1
  for (const face of [[a, a + 1, b], [b, a + 1, b + 1]]) {
    lines.push('f ' + face.map((index) => index + 1).join(' '))
    xml.push(`<triangle v1="${face[0]}" v2="${face[1]}" v3="${face[2]}"/>`)
    offset += 12
    for (const index of face) for (const coordinate of points[index]) {
      binary.setFloat32(offset, coordinate, true)
      offset += 4
    }
    offset += 2
  }
}
const obj = new TextEncoder().encode(lines.join('\n'))
const model = `<model><resources><object id="1"><mesh><vertices>${xml.join('')}</triangles></mesh></object></resources><build><item objectid="1"/></build></model>`
const archive = zipSync({ '3D/3dmodel.model': new TextEncoder().encode(model) }).slice()
const stl = measure('STL', () => parseMesh('stl', binary.buffer))
assert.equal(stl.triangles, triangles)
assert.deepEqual(stl.dimensions, [width, height, 10])
assert.deepEqual(measure('OBJ', () => parseMesh('obj', obj.buffer)).positions, stl.positions)
assert.deepEqual(measure('3MF', () => parseMesh('3mf', archive.buffer), 5).positions, stl.positions)

const side = 740
const grid = new Float32Array(side * side * 18)
let at = 0
function point(x: number, y: number) {
  grid[at++] = x
  grid[at++] = y
  grid[at++] = Math.sin(x / 40)
}
for (let x = 0; x < side; x++) for (let y = 0; y < side; y++) {
  point(x, y); point(x + 1, y); point(x, y + 1)
  point(x + 1, y); point(x + 1, y + 1); point(x, y + 1)
}
assert.equal(measure('Simplify', () => normalizeMesh(grid, 'mm'), 5).simplifiedTo, 424116)
