import { useEffect, useMemo, useRef, useState, type ComponentRef } from 'react'
import { Canvas, useThree } from '@react-three/fiber'
import { OrbitControls } from '@react-three/drei'
import { BufferAttribute, BufferGeometry, DoubleSide, PerspectiveCamera, Vector3 } from 'three'
import { checkPreviewSize, type MeshData, type MeshReply, type MeshRequest } from './meshPreview'

type ViewRequest = { reset: boolean }
type DisplayOptions = { color: string; wireframe: boolean; grid: boolean; axes: boolean }
type LoadState = { status: string } | { mesh: MeshData } | { error: string }

function MeshScene({ mesh, options, view }: { mesh: MeshData; options: DisplayOptions; view: ViewRequest }) {
  const { camera, gl } = useThree()
  const controls = useRef<ComponentRef<typeof OrbitControls>>(null)
  const geometry = useMemo(() => {
    const shape = new BufferGeometry()
    shape.setAttribute('position', new BufferAttribute(mesh.positions, 3))
    shape.computeVertexNormals()
    return shape
  }, [mesh])

  useEffect(() => () => geometry.dispose(), [geometry])
  useEffect(() => {
    const orbit = controls.current
    orbit?.listenToKeyEvents(gl.domElement)
    return () => orbit?.stopListenToKeyEvents()
  }, [gl])
  useEffect(() => {
    if (!(camera instanceof PerspectiveCamera) || !controls.current) return
    const orbit = controls.current
    const direction = view.reset ? new Vector3(3, -4, 3) : camera.position.clone().sub(orbit.target)
    const vertical = camera.fov * Math.PI / 360
    const horizontal = Math.atan(Math.tan(vertical) * camera.aspect)
    const distance = mesh.radius / Math.sin(Math.min(vertical, horizontal)) * 1.15
    orbit.target.set(0, 0, 0)
    camera.position.copy(direction.normalize().multiplyScalar(distance))
    orbit.update()
  }, [camera, mesh.radius, view])

  return (
    <>
      <ambientLight intensity={0.85} />
      <directionalLight position={[3, -4, 5]} intensity={2} />
      <directionalLight position={[-3, 2, 1]} intensity={0.8} />
      <mesh geometry={geometry}>
        <meshStandardMaterial color={options.color} wireframe={options.wireframe} side={DoubleSide} />
      </mesh>
      {options.grid && <gridHelper args={[5, 10, '#657782', '#344451']} rotation={[Math.PI / 2, 0, 0]}
        position={[0, 0, -mesh.dimensions[2] / Math.max(...mesh.dimensions)]} />}
      {options.axes && <axesHelper args={[1.5]} />}
      <OrbitControls ref={controls} domElement={gl.domElement} minDistance={0.1} maxDistance={120} />
    </>
  )
}

function canRenderMesh() {
  try {
    const context = document.createElement('canvas').getContext('webgl2')
    if (!context) return false
    context.getExtension('WEBGL_lose_context')?.loseContext()
    return true
  } catch {
    return false
  }
}

function MeshViewport({ mesh }: { mesh: MeshData }) {
  const [webgl] = useState(canRenderMesh)
  const [view, setView] = useState<ViewRequest>({ reset: true })
  const [options, setOptions] = useState<DisplayOptions>({ color: '#67aab7', wireframe: false, grid: true, axes: true })
  const [fullscreenError, setFullscreenError] = useState('')
  const viewport = useRef<HTMLDivElement>(null)

  async function toggleFullscreen() {
    setFullscreenError('')
    try {
      if (document.fullscreenElement === viewport.current) await document.exitFullscreen()
      else await viewport.current?.requestFullscreen()
    } catch {
      setFullscreenError('Fullscreen could not be opened.')
    }
  }

  if (!webgl) return <p role="status">WebGL 2 is unavailable. You can still inspect the measurements or download the original.</p>
  return (
    <div ref={viewport} className="mesh-viewport">
      <div className="mesh-toolbar">
        <button type="button" onClick={() => setView({ reset: false })}>Fit view</button>
        <button type="button" onClick={() => setView({ reset: true })}>Reset view</button>
        {document.fullscreenEnabled && <button type="button" onClick={() => void toggleFullscreen()}>Toggle fullscreen</button>}
        <label><input type="checkbox" checked={options.wireframe}
          onChange={(event) => setOptions({ ...options, wireframe: event.target.checked })} /> Wireframe</label>
        <label><input type="checkbox" checked={options.grid}
          onChange={(event) => setOptions({ ...options, grid: event.target.checked })} /> Grid</label>
        <label><input type="checkbox" checked={options.axes}
          onChange={(event) => setOptions({ ...options, axes: event.target.checked })} /> Axes</label>
        <label>Color <input type="color" value={options.color}
          onChange={(event) => setOptions({ ...options, color: event.target.value })} /></label>
      </div>
      {fullscreenError && <p role="alert">{fullscreenError}</p>}
      <p className="mesh-help">Drag to orbit, right-drag or use arrow keys to pan, and scroll to zoom.</p>
      <div className="mesh-canvas">
        <Canvas frameloop="demand" dpr={[1, 2]}
          camera={{ position: [3, -4, 3], up: [0, 0, 1], fov: 45, near: 0.01, far: 300 }}
          onCreated={({ gl }) => {
            gl.domElement.tabIndex = 0
            gl.domElement.setAttribute('aria-label', '3D model viewport')
          }}>
          <MeshScene mesh={mesh} options={options} view={view} />
        </Canvas>
      </div>
    </div>
  )
}

function dimension(value: number) {
  return value.toLocaleString(undefined, { maximumSignificantDigits: 5 })
}

export default function MeshViewer({ url, sizeBytes, format }: MeshRequest) {
  const [state, setState] = useState<LoadState>({ status: 'Loading mesh…' })

  useEffect(() => {
    let worker: Worker
    try {
      checkPreviewSize(sizeBytes)
      worker = new Worker(new URL('./mesh.worker.ts', import.meta.url), { type: 'module' })
    } catch (failure) {
      setState({ error: failure instanceof Error ? failure.message : 'The mesh could not be loaded.' })
      return
    }
    let timer: ReturnType<typeof setTimeout>
    function finish(next: LoadState) {
      clearTimeout(timer)
      worker.terminate()
      setState(next)
    }
    timer = setTimeout(() => finish({ error: 'The file took too long to download.' }), 60_000)
    worker.onmessage = ({ data }: MessageEvent<MeshReply>) => {
      if (data.type === 'parsing') {
        clearTimeout(timer)
        setState({ status: 'Parsing mesh…' })
        timer = setTimeout(() => finish({ error: 'The mesh took too long to parse.' }), 15_000)
      } else {
        finish(data.type === 'ready' ? { mesh: data.mesh } : { error: data.message })
      }
    }
    worker.onerror = () => finish({ error: 'The mesh worker could not load this preview.' })
    worker.postMessage({ url, sizeBytes, format } satisfies MeshRequest)
    return () => {
      clearTimeout(timer)
      worker.terminate()
    }
  }, [url, sizeBytes, format])

  if ('status' in state) return <p role="status">{state.status}</p>
  if ('error' in state) return <p role="alert">{state.error}</p>
  const { mesh } = state
  return (
    <>
      <MeshViewport mesh={mesh} />
      <dl className="mesh-measurements">
        <dt>Dimensions (X × Y × Z)</dt><dd>{mesh.dimensions.map(dimension).join(' × ')} file units</dd>
        <dt>Triangles</dt><dd>{mesh.triangles.toLocaleString()}</dd>
        <dt>Triangle vertices</dt><dd>{(mesh.positions.length / 3).toLocaleString()}</dd>
      </dl>
      {format === 'stl' && <p>STL does not encode a physical unit.</p>}
    </>
  )
}
