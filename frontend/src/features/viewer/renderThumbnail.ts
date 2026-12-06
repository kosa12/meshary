import {
  AmbientLight, BufferAttribute, BufferGeometry, DirectionalLight, DoubleSide, Mesh, MeshStandardMaterial, PerspectiveCamera, Scene,
  Vector3, WebGLRenderer,
} from 'three'
import type { MeshData } from './meshPreview'

/** Thumbnails are 4:3, the shape of a library card, so they fill it. */
export const THUMBNAIL_WIDTH = 512
export const THUMBNAIL_HEIGHT = 384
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
 * Draws the mesh once, offscreen, as a 512 × 384 PNG with the viewer's default look.
 * Rejects when WebGL is unavailable; it never touches the visible page.
 */
export async function renderThumbnail(mesh: MeshData): Promise<Blob> {
  const canvas = document.createElement('canvas')
  canvas.width = THUMBNAIL_WIDTH
  canvas.height = THUMBNAIL_HEIGHT
  let renderer: WebGLRenderer
  try {
    renderer = new WebGLRenderer({ canvas, antialias: true, preserveDrawingBuffer: true })
  } catch {
    throw new Error('WebGL 2 is unavailable, so no thumbnail was drawn.')
  }
  const geometry = new BufferGeometry()
  const material = new MeshStandardMaterial({ color: '#fbfcfb', side: DoubleSide })
  try {
    renderer.setSize(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT, false)
    renderer.setClearColor('#182630')
    geometry.setAttribute('position', new BufferAttribute(mesh.positions, 3))
    geometry.computeVertexNormals()

    const scene = new Scene()
    const front = new DirectionalLight('#ffffff', 2)
    front.position.set(3, -4, 5)
    const fill = new DirectionalLight('#ffffff', 0.8)
    fill.position.set(-3, 2, 1)
    scene.add(new AmbientLight('#ffffff', 0.85), front, fill, new Mesh(geometry, material))

    const camera = new PerspectiveCamera(FIELD_OF_VIEW, THUMBNAIL_WIDTH / THUMBNAIL_HEIGHT, 0.1, 1000)
    camera.position.set(...cameraPosition(mesh.radius, THUMBNAIL_WIDTH / THUMBNAIL_HEIGHT))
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
