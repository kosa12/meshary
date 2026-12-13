import { useEffect, useRef, useState } from 'react'
import { Canvas, useFrame, useThree } from '@react-three/fiber'
import { OrbitControls } from '@react-three/drei'
import { DoubleSide, type Group, PerspectiveCamera } from 'three'
import type { DraftFile } from '../files/types'
import { loadMesh } from './loadMesh'
import { canRenderMesh, meshFormat } from './meshPreview'
import type { Comparison } from './meshChanges'

function Faces({ positions, color, ghost = false }: { positions: Float32Array; color: string; ghost?: boolean }) {
  if (!positions.length) return null
  return <mesh>
    <bufferGeometry>
      <bufferAttribute attach="attributes-position" args={[positions, 3]} />
    </bufferGeometry>
    <meshStandardMaterial color={color} flatShading side={DoubleSide} transparent={ghost}
      opacity={ghost ? 0.48 : 1} depthWrite={!ghost} />
  </mesh>
}

// Both halves use one camera and one WebGL context, including on touch devices.
function Scene({ result, split }: { result: Comparison; split: boolean }) {
  const old = useRef<Group>(null)
  const next = useRef<Group>(null)
  const gl = useThree(state => state.gl)
  useFrame(({ camera, scene, size }) => {
    if (!(camera instanceof PerspectiveCamera) || !old.current || !next.current) return
    const width = split ? size.width / 2 : size.width
    camera.aspect = width / size.height
    camera.fov = 2 * Math.atan(0.42 / Math.min(1, camera.aspect)) * 180 / Math.PI
    camera.updateProjectionMatrix()
    gl.setScissorTest(split)
    for (let i = 0; i < (split ? 2 : 1); i++) {
      old.current.visible = i === 0
      next.current.visible = !split || i === 1
      gl.setViewport(i * width, 0, width, size.height)
      gl.setScissor(i * width, 0, width, size.height)
      gl.render(scene, camera)
    }
    gl.setScissorTest(false)
    gl.setViewport(0, 0, size.width, size.height)
  }, 1)
  return <>
    <ambientLight intensity={1.4} />
    <directionalLight position={[4, -3, 5]} intensity={2.2} />
    <directionalLight position={[-3, 2, -4]} intensity={1.2} />
    <Faces positions={result.same} color="#a6b0bd" />
    <group ref={old}><Faces positions={result.removed} color="#ef5959" ghost={!split} /></group>
    <group ref={next}><Faces positions={result.added} color="#22b783" /></group>
    <OrbitControls domElement={gl.domElement} minDistance={0.1} maxDistance={120} />
  </>
}

const number = (value: number) => value.toLocaleString(undefined, { maximumFractionDigits: 3 })

export default function MeshComparison({ before, after, left, right, from, to }: {
  before: DraftFile; after: DraftFile; left: string; right: string; from: string; to: string
}) {
  const [result, setResult] = useState<Comparison>()
  const [error, setError] = useState('')
  const [webgl] = useState(canRenderMesh)
  const [split, setSplit] = useState(false)
  useEffect(() => {
    const controller = new AbortController()
    let worker: Worker | undefined
    let timeout: ReturnType<typeof setTimeout>
    const load = async (file: DraftFile, base: string) => {
      const mesh = await loadMesh({ url: base + '/' + file.id, format: meshFormat(file.path)!, sizeBytes: file.sizeBytes }, controller.signal)
      return { ...mesh, colors: undefined, threeMf: undefined }
    }
    async function run() {
      const a = await load(before, left)
      const b = await load(after, right)
      controller.signal.throwIfAborted()
      worker = new Worker(new URL('./compare.worker.ts', import.meta.url), { type: 'module' })
      function finish(data: Comparison | { error: string }) {
        clearTimeout(timeout)
        worker?.terminate()
        if ('error' in data) setError(data.error)
        else setResult(data)
      }
      worker.onmessage = event => finish(event.data)
      worker.onerror = () => finish({ error: 'Could not compare these meshes.' })
      timeout = setTimeout(() => finish({ error: 'The comparison took too long.' }), 30000)
      worker.postMessage([a, b], [a.positions.buffer, b.positions.buffer])
    }
    run().catch(reason => { if (!controller.signal.aborted) setError(reason.message || 'Could not load comparison.') })
    return () => { controller.abort(); clearTimeout(timeout); worker?.terminate() }
  }, [before, after, left, right])
  if (error) return <p role="alert">{error}</p>
  if (!result) return <p role="status">Comparing meshes…</p>
  const unit = result.before.unit ?? 'file units'
  const metrics = [...result.before.dimensions, result.before.triangles]
  const updated = [...result.after.dimensions, result.after.triangles]
  return <>
    {webgl ? <>
    <div className="compare-modes">
      <button aria-pressed={!split} onClick={() => setSplit(false)}>Overlay</button>
      <button aria-pressed={split} onClick={() => setSplit(true)}>Side by side</button>
    </div>
    <div className={split ? 'mesh-canvas split' : 'mesh-canvas'}>
      <Canvas frameloop="demand" dpr={[1, 2]} camera={{ position: [3, -4, 3], up: [0, 0, 1], near: 0.01, far: 300 }}>
        <Scene result={result} split={split} />
      </Canvas>
    </div>
    </> : <p role="status">WebGL 2 is unavailable. You can still compare measurements and face counts.</p>}
    <div className="face-key">
      <span>{from} · {number(result.removed.length / 9)} removed</span>
      <span>{to} · {number(result.added.length / 9)} added</span>
    </div>
    <table className="metrics">
      <thead><tr><th>{unit}</th><th>{from}</th><th>{to}</th><th>Change</th></tr></thead>
      <tbody>{['X','Y','Z','Triangles'].map((axis, i) => {
        const delta = updated[i] - metrics[i]
        return <tr key={axis}><th>{axis}</th><td>{number(metrics[i])}</td><td>{number(updated[i])}</td>
          <td>{delta > 0 ? '+' : ''}{number(delta)}</td></tr>
      })}</tbody>
    </table>
    <small>{result.before.simplifiedTo || result.after.simplifiedTo ? 'Simplified previews. ' : ''}
      Colors compare triangle faces in file coordinates. Rebuilding the mesh can change faces without changing the shape.</small>
  </>
}
