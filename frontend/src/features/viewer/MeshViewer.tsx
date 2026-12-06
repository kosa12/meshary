import { THUMBNAIL_HEIGHT, THUMBNAIL_WIDTH } from './renderThumbnail'
import { Fragment, useContext, useEffect, useMemo, useRef, useState, type ComponentRef, type RefObject } from 'react'
import { MeshColorContext } from '../../lib/meshColor'
import { Canvas, useThree } from '@react-three/fiber'
import { Camera, Focus, Maximize, RotateCcw } from 'lucide-react'
import { OrbitControls } from '@react-three/drei'
import { BufferAttribute, BufferGeometry, Color, DoubleSide, PerspectiveCamera, SRGBColorSpace, Vector3 } from 'three'
import { checkPreviewSize, extractionReport, type ExtractionReport, type MeshData, type MeshReply, type MeshRequest, type ThreeMfInfo } from './meshPreview'
import { cacheMesh, cachedMesh } from './meshCache'

type ViewRequest = { reset: boolean }
type DisplayOptions = { color: string; wireframe: boolean; grid: boolean; axes: boolean; fileColors: boolean }
/** The last mesh stays on screen while the next file loads, so the 3D canvas is kept and only the model changes. */
type LoadState = { mesh: MeshData | null; status: string | null; error: string | null }
type SaveThumbnail = (image: Blob) => Promise<void>

function MeshScene({ mesh, options, view, capture }: {
  mesh: MeshData
  options: DisplayOptions
  view: ViewRequest
  capture: RefObject<(() => Promise<Blob>) | null>
}) {
  const { camera, gl, scene } = useThree()
  const controls = useRef<ComponentRef<typeof OrbitControls>>(null)
  const geometry = useMemo(() => {
    const shape = new BufferGeometry()
    shape.setAttribute('position', new BufferAttribute(mesh.positions, 3))
    shape.computeVertexNormals()
    return shape
  }, [mesh])

  useEffect(() => () => geometry.dispose(), [geometry])
  const fileColors = options.fileColors && mesh.colors !== undefined
  // The file's colors are sRGB; parts it gives no color for use the color chosen in the viewer.
  const colorAttribute = useMemo(() => {
    if (!fileColors || !mesh.colors) return null
    const fallback = new Color(options.color)
    const linear = Array.from({ length: 256 }, (_, step) => new Color().setRGB(step / 255, step / 255, step / 255, SRGBColorSpace).r)
    const result = new Float32Array(mesh.colors.length)
    for (let i = 0; i < result.length; i += 3) {
      if (mesh.colors[i] < 0) {
        result[i] = fallback.r
        result[i + 1] = fallback.g
        result[i + 2] = fallback.b
      } else {
        result[i] = linear[Math.round(mesh.colors[i] * 255)]
        result[i + 1] = linear[Math.round(mesh.colors[i + 1] * 255)]
        result[i + 2] = linear[Math.round(mesh.colors[i + 2] * 255)]
      }
    }
    return new BufferAttribute(result, 3)
  }, [fileColors, mesh.colors, options.color])
  useEffect(() => {
    if (colorAttribute) geometry.setAttribute('color', colorAttribute)
    else geometry.deleteAttribute('color')
  }, [geometry, colorAttribute])
  useEffect(() => {
    capture.current = () => {
      const thumbnail = document.createElement('canvas')
      thumbnail.width = THUMBNAIL_WIDTH
      thumbnail.height = THUMBNAIL_HEIGHT
      const context = thumbnail.getContext('2d')
      const source = gl.domElement
      if (!context || !source.width || !source.height) return Promise.reject(new Error('The preview is not ready to capture.'))
      // Capture immediately after rendering, while the WebGL drawing buffer is valid.
      gl.render(scene, camera)
      // Fill the 4:3 frame from the middle of the view, cropping what does not fit instead of leaving bars.
      const scale = Math.max(THUMBNAIL_WIDTH / source.width, THUMBNAIL_HEIGHT / source.height)
      const width = source.width * scale
      const height = source.height * scale
      context.fillStyle = '#182630'
      context.fillRect(0, 0, THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT)
      context.drawImage(source, (THUMBNAIL_WIDTH - width) / 2, (THUMBNAIL_HEIGHT - height) / 2, width, height)
      return new Promise<Blob>((resolve, reject) => thumbnail.toBlob(
        (image) => image ? resolve(image) : reject(new Error('Could not generate the thumbnail.')), 'image/png',
      ))
    }
    return () => { capture.current = null }
  }, [camera, capture, gl, scene])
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
        <meshStandardMaterial key={fileColors ? 'file' : 'plain'} color={fileColors ? '#ffffff' : options.color} vertexColors={fileColors}
          wireframe={options.wireframe} side={DoubleSide} />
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

function MeshViewport({ mesh, onThumbnail, thumbnailBusy }: {
  mesh: MeshData
  onThumbnail: SaveThumbnail
  thumbnailBusy: boolean
}) {
  const [webgl] = useState(canRenderMesh)
  const [view, setView] = useState<ViewRequest>({ reset: true })
  const defaultColor = useContext(MeshColorContext)
  const [options, setOptions] = useState<DisplayOptions>({ color: defaultColor, wireframe: false, grid: true, axes: true, fileColors: true })
  const [fullscreenError, setFullscreenError] = useState('')
  const [captureError, setCaptureError] = useState('')
  const [capturing, setCapturing] = useState(false)
  const viewport = useRef<HTMLDivElement>(null)
  const capture = useRef<(() => Promise<Blob>) | null>(null)

  async function toggleFullscreen() {
    setFullscreenError('')
    try {
      if (document.fullscreenElement === viewport.current) await document.exitFullscreen()
      else await viewport.current?.requestFullscreen()
    } catch {
      setFullscreenError('Fullscreen could not be opened.')
    }
  }

  async function saveView() {
    setCaptureError('')
    setCapturing(true)
    try {
      if (!capture.current) throw new Error('The preview is not ready to capture.')
      await onThumbnail(await capture.current())
    } catch (failure) {
      setCaptureError(failure instanceof Error ? failure.message : 'Could not generate the thumbnail.')
    } finally {
      setCapturing(false)
    }
  }

  if (!webgl) return <p role="status">WebGL 2 is unavailable. You can still inspect the measurements or download the original.</p>
  return (
    <div ref={viewport} className="mesh-viewport">
      <div className="mesh-toolbar">
        <div className="mesh-tools">
          <button type="button" className="icon-button" aria-label="Fit view" title="Fit view" onClick={() => setView({ reset: false })}><Focus size={16} aria-hidden="true" /></button>
          <button type="button" className="icon-button" aria-label="Reset view" title="Reset view" onClick={() => setView({ reset: true })}><RotateCcw size={16} aria-hidden="true" /></button>
          {document.fullscreenEnabled && <button type="button" className="icon-button" aria-label="Toggle fullscreen" title="Toggle fullscreen" onClick={() => void toggleFullscreen()}><Maximize size={16} aria-hidden="true" /></button>}
        </div>
        <div className="mesh-tools">
          <label className="toggle"><input type="checkbox" checked={options.wireframe}
            onChange={(event) => setOptions({ ...options, wireframe: event.target.checked })} /> Wireframe</label>
          <label className="toggle"><input type="checkbox" checked={options.grid}
            onChange={(event) => setOptions({ ...options, grid: event.target.checked })} /> Grid</label>
          <label className="toggle"><input type="checkbox" checked={options.axes}
            onChange={(event) => setOptions({ ...options, axes: event.target.checked })} /> Axes</label>
          {mesh.colors && <label className="toggle"><input type="checkbox" checked={options.fileColors}
            onChange={(event) => setOptions({ ...options, fileColors: event.target.checked })} /> File colors</label>}
          <label className="swatch" title="Model color"><span className="visually-hidden">Color</span><input type="color" value={options.color}
            onChange={(event) => setOptions({ ...options, color: event.target.value })} /></label>
        </div>
        <button type="button" className="thumb-button" disabled={capturing || thumbnailBusy} onClick={() => void saveView()}><Camera size={16} aria-hidden="true" />Use view as thumbnail</button>
      </div>
      {fullscreenError && <p role="alert">{fullscreenError}</p>}
      {captureError && <p role="alert">{captureError}</p>}
      <div className="mesh-canvas">
        <Canvas frameloop="demand" dpr={[1, 2]}
          camera={{ position: [3, -4, 3], up: [0, 0, 1], fov: 45, near: 0.01, far: 300 }}
          onCreated={({ gl }) => {
            gl.domElement.tabIndex = 0
            gl.domElement.setAttribute('aria-label', '3D model viewport')
          }}>
          <MeshScene mesh={mesh} options={options} view={view} capture={capture} />
        </Canvas>
      </div>
      <p className="mesh-help">Drag to orbit, right-drag or use arrow keys to pan, and scroll to zoom.</p>
    </div>
  )
}

function dimension(value: number) {
  return value.toLocaleString(undefined, { maximumSignificantDigits: 5 })
}

function duration(seconds: number) {
  const minutes = Math.round(seconds / 60)
  return minutes < 60 ? `${minutes} min` : `${Math.floor(minutes / 60)} h ${minutes % 60} min`
}

function ThreeMfDetails({ info, onThumbnail, thumbnailBusy }: {
  info: ThreeMfInfo
  onThumbnail: SaveThumbnail
  thumbnailBusy: boolean
}) {
  const slicer = info.slicer
  const rows: [string, string | number | null][] = [
    ['Printable objects', info.objects], ['Title', info.title], ['Designer', info.designer],
    ['License', info.license], ['Created with', info.application],
    ['Printer', slicer?.printer ?? null], ['Print profile', slicer?.printProfile ?? null],
    ['Layer height', slicer?.layerHeight == null ? null : `${slicer.layerHeight} mm`],
    ['Nozzle', slicer?.nozzle == null ? null : `${slicer.nozzle} mm`],
    ['Filament types', slicer && slicer.filaments.length > 0 ? slicer.filaments.join(', ') : null],
    ['Estimated print time', slicer?.printSeconds == null ? null : duration(slicer.printSeconds)],
    ['Filament weight', slicer?.weightGrams == null ? null : `${slicer.weightGrams.toLocaleString(undefined, { maximumFractionDigits: 1 })} g`],
  ]
  return (
    <>
      <dl className="mesh-measurements slicer-details">
        {rows.map(([label, value]) => <Fragment key={label}><dt>{label}</dt><dd>{value ?? 'Unavailable'}</dd></Fragment>)}
      </dl>
      <p>3MF previews show geometry only. Colors, materials, textures, modifiers and print settings are not shown. Printer details and print estimates appear only when a supported slicer saved them.</p>
      {info.thumbnail && <button type="button" disabled={thumbnailBusy}
        onClick={() => void onThumbnail(new Blob([info.thumbnail!], { type: 'image/png' }))}>Use embedded thumbnail</button>}
    </>
  )
}

export default function MeshViewer({ url, sizeBytes, format, onThumbnail, thumbnailBusy, onExtracted }: MeshRequest & {
  onThumbnail: SaveThumbnail
  thumbnailBusy: boolean
  onExtracted: (report: ExtractionReport) => void
}) {
  const [state, setState] = useState<LoadState>({ mesh: null, status: 'Loading mesh…', error: null })
  const extracted = useRef(onExtracted)
  extracted.current = onExtracted

  useEffect(() => {
    let worker: Worker
    const key = `${format}:${sizeBytes}:${url}`
    const cached = cachedMesh(key)
    if (cached) {
      setState({ mesh: cached, status: null, error: null })
      extracted.current(extractionReport(cached))
      return
    }
    setState((current) => ({ mesh: current.mesh, status: 'Loading mesh…', error: null }))
    try {
      checkPreviewSize(sizeBytes)
      worker = new Worker(new URL('./mesh.worker.ts', import.meta.url), { type: 'module' })
    } catch (failure) {
      const error = failure instanceof Error ? failure.message : 'The mesh could not be loaded.'
      setState({ mesh: null, status: null, error })
      extracted.current(extractionReport({ error }))
      return
    }
    let timer: ReturnType<typeof setTimeout>
    function finish(result: { mesh: MeshData } | { error: string }) {
      clearTimeout(timer)
      worker.terminate()
      if ('mesh' in result) cacheMesh(key, result.mesh)
      setState('mesh' in result ? { mesh: result.mesh, status: null, error: null } : { mesh: null, status: null, error: result.error })
      extracted.current(extractionReport('mesh' in result ? result.mesh : result))
    }
    timer = setTimeout(() => finish({ error: 'The file took too long to download.' }), 60_000)
    worker.onmessage = ({ data }: MessageEvent<MeshReply>) => {
      if (data.type === 'parsing') {
        clearTimeout(timer)
        setState((current) => ({ ...current, status: 'Parsing mesh…' }))
        timer = setTimeout(() => finish({ error: 'The mesh took too long to parse.' }), format === 'step' ? 60_000 : 15_000)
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

  const { mesh, status, error } = state
  if (error) return <p role="alert">{error}</p>
  if (!mesh) return <p role="status">{status}</p>
  return (
    <>
      <div className="viewer-stage">
        <MeshViewport mesh={mesh} onThumbnail={onThumbnail} thumbnailBusy={thumbnailBusy} />
        {status && <p role="status" className="viewer-status">{status}</p>}
      </div>
      <dl className="mesh-measurements">
        <dt>Dimensions (X × Y × Z)</dt><dd>{mesh.dimensions.map(dimension).join(' × ')} {mesh.unit ?? 'file units'}</dd>
        <dt>Triangles</dt><dd>{mesh.triangles.toLocaleString()}</dd>
        <dt>Triangle vertices</dt><dd>{(mesh.positions.length / 3).toLocaleString()}</dd>
      </dl>
      {mesh.simplifiedTo !== undefined && (
        <p role="note">This file has {mesh.triangles.toLocaleString()} triangles, so the preview is simplified to {mesh.simplifiedTo.toLocaleString()}.
          It is not 100% accurate: fine details may be missing or blocky. The dimensions and the downloaded file are the original.</p>
      )}
      {mesh.colors && <p>Colors come from the file: its materials, or the filament colors of the slicer project. Parts the file does not color use your color, and multi-color painting is not shown.</p>}
      {format === 'stl' && <p>STL does not encode a physical unit.</p>}
      {format === 'step' && <p>STEP previews are tessellated approximations of the original CAD surfaces. Assemblies, colors and product data are not shown.</p>}
      {mesh.threeMf && <ThreeMfDetails info={mesh.threeMf} onThumbnail={onThumbnail} thumbnailBusy={thumbnailBusy} />}
    </>
  )
}
