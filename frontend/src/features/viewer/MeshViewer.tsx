import { renderThumbnail, THUMBNAIL_HEIGHT, THUMBNAIL_WIDTH } from './renderThumbnail'
import { springStrip, type StripMotion } from './springStrip'
import { Fragment, useContext, useEffect, useMemo, useRef, useState, type ComponentRef, type RefObject } from 'react'
import { MeshColorContext } from '../../lib/meshColor'
import { Canvas, useThree } from '@react-three/fiber'
import { Camera, Focus, ImageIcon, Layers, Maximize, RotateCcw } from 'lucide-react'
import { OrbitControls } from '@react-three/drei'
import { BufferAttribute, BufferGeometry, Color, DoubleSide, NeutralToneMapping, PerspectiveCamera, PMREMGenerator, SRGBColorSpace, Vector3 } from 'three'
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js'
import { checkPreviewSize, extractionReport, type ExtractionReport, type MeshData, type MeshReply, type MeshRequest, type Plate, type ThreeMfInfo } from './meshPreview'
import { plateMesh } from './meshGeometry'
import { cacheMesh, cachedMesh } from './meshCache'

type ViewRequest = { reset: boolean }
type DisplayOptions = { color: string; wireframe: boolean; grid: boolean; axes: boolean; fileColors: boolean }
/** The last mesh stays on screen while the next file loads, so the 3D canvas is kept and only the model changes. */
type LoadState = { mesh: MeshData | null; status: string | null; error: string | null }
type SaveThumbnail = (image: Blob) => Promise<void>

// Colors are drawn between charcoal and light grey, as slicers draw filament: black keeps its shape against the dark
// viewer, and white keeps its shading instead of turning into a flat white shape.
const shade = (value: number) => 0.3 + value * 0.58

function shown(color: string) {
  const picked = new Color(color).convertLinearToSRGB()
  return new Color().setRGB(shade(picked.r), shade(picked.g), shade(picked.b), SRGBColorSpace)
}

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
    const fallback = shown(options.color)
    const linear = Array.from({ length: 256 }, (_, step) => new Color().setRGB(shade(step / 255), 0, 0, SRGBColorSpace).r)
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
  // A generated studio room lights the model from every side: soft shading on white parts, highlights on dark ones.
  useEffect(() => {
    const generator = new PMREMGenerator(gl)
    const room = new RoomEnvironment()
    const environment = generator.fromScene(room, 0.04).texture
    scene.environment = environment
    scene.environmentIntensity = 0.55
    return () => {
      scene.environment = null
      environment.dispose()
      room.dispose()
      generator.dispose()
    }
  }, [gl, scene])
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
      <directionalLight position={[3, -4, 4.5]} intensity={1.3} />
      {/* A soft fill from the other side, so faces turned away from the key light are not lost on dark parts. */}
      <directionalLight position={[-4, -3, 1.5]} intensity={0.6} />
      <mesh geometry={geometry}>
        <meshStandardMaterial key={fileColors ? 'file' : 'plain'} color={fileColors ? '#ffffff' : shown(options.color)} vertexColors={fileColors}
          wireframe={options.wireframe} side={DoubleSide} roughness={0.45} metalness={0} />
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
        <Canvas frameloop="demand" dpr={[1, 2]} gl={{ toneMapping: NeutralToneMapping, toneMappingExposure: 0.9 }}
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

/**
 * The picture cut to a square around its visible pixels with a small margin, since a slicer draws the whole bed and the
 * parts fill a corner of it. Null when nothing is visible: slicers save a fully transparent picture for a plate they never drew.
 */
async function cropToParts(picture: Blob): Promise<Blob | null> {
  try {
    const bitmap = await createImageBitmap(picture)
    const { width, height } = bitmap
    const source = document.createElement('canvas')
    source.width = width
    source.height = height
    const context = source.getContext('2d')
    if (!context) return picture
    context.drawImage(bitmap, 0, 0)
    bitmap.close()
    const { data } = context.getImageData(0, 0, width, height)
    let left = width, top = height, right = -1, bottom = -1
    for (let y = 0; y < height; y++) {
      for (let x = 0; x < width; x++) {
        if (data[(y * width + x) * 4 + 3] === 0) continue
        left = Math.min(left, x)
        right = Math.max(right, x)
        top = Math.min(top, y)
        bottom = Math.max(bottom, y)
      }
    }
    if (right < 0) return null
    const side = Math.ceil(Math.max(right - left + 1, bottom - top + 1) * 1.15)
    const square = document.createElement('canvas')
    square.width = side
    square.height = side
    square.getContext('2d')!.drawImage(source, Math.round(side / 2 - (left + right + 1) / 2), Math.round(side / 2 - (top + bottom + 1) / 2))
    return await new Promise<Blob>((resolve) => square.toBlob((cropped) => resolve(cropped ?? picture), 'image/png'))
  } catch {
    // A picture this browser cannot read is shown as it is.
    return picture
  }
}

/** Each plate's slicer picture cropped to its parts, or one drawn from its parts when the slicer's is blank or missing. */
type PlatePicture = { url: string; drawn: boolean } | null

function PlatePicker({ mesh, plates, selected, onSelect, onThumbnail, thumbnailBusy }: {
  mesh: MeshData
  plates: Plate[]
  selected: number | null
  onSelect: (index: number | null) => void
  onThumbnail: SaveThumbnail
  thumbnailBusy: boolean
}) {
  const [pictures, setPictures] = useState<PlatePicture[]>([])
  useEffect(() => {
    let cancelled = false
    const made: string[] = []
    void (async () => {
      const found: PlatePicture[] = []
      // One plate at a time: each drawing opens and closes its own WebGL context.
      for (const plate of plates) {
        const saved = plate.image && await cropToParts(new Blob([plate.image], { type: 'image/png' }))
        const drawn = saved ? null
          : await Promise.resolve().then(() => renderThumbnail(plateMesh(mesh, plate), { width: 256, height: 256, background: null })).then(cropToParts).catch(() => null)
        if (cancelled) return
        const picture = saved ?? drawn
        const url = picture && URL.createObjectURL(picture)
        if (url) made.push(url)
        found.push(url ? { url, drawn: drawn !== null } : null)
        setPictures([...found])
      }
    })()
    return () => {
      cancelled = true
      made.forEach((url) => URL.revokeObjectURL(url))
    }
  }, [mesh, plates])
  // Only the slicer's own picture is offered as the thumbnail; a drawn one is square, and the viewer can save a better view.
  const image = selected === null || pictures[selected]?.drawn ? null : plates[selected].image
  const strip = useRef<HTMLDivElement>(null)
  const motion = useRef<StripMotion | null>(null)
  useEffect(() => {
    motion.current = springStrip(strip.current!)
    return () => motion.current?.dispose()
  }, [])
  // A chosen plate half out of view moves to the middle of the strip.
  const centre = (plate: HTMLElement) => motion.current?.centre(plate)
  return (
    <div className="plates">
      {/* Mouse drag, the wheel and choosing a plate move the strip on a spring; touch and trackpads scroll it natively. */}
      <div ref={strip} className="plate-picker" role="group" aria-label="Plates">
        <button type="button" className="plate" aria-pressed={selected === null} onClick={(event) => { centre(event.currentTarget); onSelect(null) }}>
          <span className="plate-image"><Layers size={20} aria-hidden="true" /></span>All plates</button>
        {plates.map((plate, at) => (
          <button key={plate.id} type="button" className="plate" aria-pressed={selected === at} onClick={(event) => { centre(event.currentTarget); onSelect(at) }}>
            <span className="plate-image">{pictures[at] ? <img src={pictures[at].url} alt="" /> : plate.id}</span>{plate.name ?? `Plate ${plate.id}`}
          </button>
        ))}
      </div>
      {image && <button type="button" className="thumb-button" disabled={thumbnailBusy}
        onClick={() => void onThumbnail(new Blob([image], { type: 'image/png' }))}><ImageIcon size={16} aria-hidden="true" />Use plate picture as thumbnail</button>}
    </div>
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
  const plates = mesh?.threeMf?.plates ?? []
  // The chosen plate belongs to the mesh it was chosen on; another file starts on all plates.
  const [choice, setChoice] = useState<{ mesh: MeshData; index: number } | null>(null)
  const plate = choice && choice.mesh === mesh ? choice.index : null
  const shown = useMemo(() => {
    if (!mesh || plate === null) return mesh
    try {
      return plateMesh(mesh, mesh.threeMf!.plates[plate])
    } catch {
      return mesh
    }
  }, [mesh, plate])
  if (error) return <p role="alert">{error}</p>
  if (!mesh || !shown) return <p role="status">{status}</p>
  return (
    <>
      {plates.length > 0 && <PlatePicker mesh={mesh} plates={plates} selected={plate} onThumbnail={onThumbnail} thumbnailBusy={thumbnailBusy}
        onSelect={(index) => setChoice(index === null ? null : { mesh, index })} />}
      <div className="viewer-stage">
        <MeshViewport mesh={shown} onThumbnail={onThumbnail} thumbnailBusy={thumbnailBusy} />
        {status && <p role="status" className="viewer-status">{status}</p>}
      </div>
      <dl className="mesh-measurements">
        <dt>{plate === null ? 'Dimensions' : `Plate ${plates[plate].id} dimensions`} (X × Y × Z)</dt><dd>{shown.dimensions.map(dimension).join(' × ')} {mesh.unit ?? 'file units'}</dd>
        <dt>Triangles</dt><dd>{shown.triangles.toLocaleString()}</dd>
        <dt>Triangle vertices</dt><dd>{(shown.positions.length / 3).toLocaleString()}</dd>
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
