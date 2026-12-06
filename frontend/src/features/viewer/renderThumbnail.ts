import {
  AmbientLight, BufferAttribute, BufferGeometry, DirectionalLight, DoubleSide, Mesh, MeshStandardMaterial, PerspectiveCamera, Scene,
  Vector3, WebGLRenderer,
} from 'three'
import type { MeshData } from './meshPreview'

export const THUMBNAIL_SIZE = 512
const FIELD_OF_VIEW = 75

/** The camera position that fits a mesh of the given radius, looking from the same angle as the interactive viewer. */
export function cameraPosition(radius: number, aspect = 1, fov = FIELD_OF_VIEW): [number, number, number] {
  const vertical = fov * Math.PI / 360
  const horizontal = Math.atan(Math.tan(vertical) * aspect)
  const distance = radius / Math.sin(Math.min(vertical, horizontal)) * 1.15
  const direction = new Vector3(3, -4, 3).normalize().multiplyScalar(distance)
  return [direction.x, direction.y, direction.z]
}

/**
 * Draws the mesh once, offscreen, as a 512 × 512 PNG with the viewer's default look.
 * Rejects when WebGL is unavailable; it never touches the visible page.
 */
export async function renderThumbnail(mesh: MeshData): Promise<Blob> {
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = THUMBNAIL_SIZE
  let renderer: WebGLRenderer
  try {
    renderer = new WebGLRenderer({ canvas, antialias: true, preserveDrawingBuffer: true })
  } catch {
    throw new Error('WebGL 2 is unavailable, so no thumbnail was drawn.')
  }
  const geometry = new BufferGeometry()
  const material = new MeshStandardMaterial({ color: '#67aab7', side: DoubleSide })
  try {
    renderer.setSize(THUMBNAIL_SIZE, THUMBNAIL_SIZE, false)
    renderer.setClearColor('#182630')
    geometry.setAttribute('position', new BufferAttribute(mesh.positions, 3))
    geometry.computeVertexNormals()

    const scene = new Scene()
    const front = new DirectionalLight('#ffffff', 2)
    front.position.set(3, -4, 5)
    const fill = new DirectionalLight('#ffffff', 0.8)
    fill.position.set(-3, 2, 1)
    scene.add(new AmbientLight('#ffffff', 0.85), front, fill, new Mesh(geometry, material))

    const camera = new PerspectiveCamera(FIELD_OF_VIEW, 1, 0.1, 1000)
    camera.position.set(...cameraPosition(mesh.radius))
    camera.lookAt(0, 0, 0)
    renderer.render(scene, camera)
    return await new Promise<Blob>((resolve, reject) => canvas.toBlob(
      (image) => image ? resolve(image) : reject(new Error('Could not generate the thumbnail.')), 'image/png',
    ))
  } finally {
    geometry.dispose()
    material.dispose()
    renderer.dispose()
    renderer.forceContextLoss()
  }
}
