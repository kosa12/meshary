declare module 'occt-import-js' {
  export type OcctMesh = {
    attributes: { position: { array: ArrayLike<number> } }
    index: { array: ArrayLike<number> }
    color?: ArrayLike<number> | null
    brep_faces?: { first: number; last: number; color: ArrayLike<number> | null }[]
  }
  export type OcctResult = { success: boolean; meshes: OcctMesh[] }
  export type Occt = { ReadStepFile(content: Uint8Array, params: null): OcctResult }
  export default function occtimportjs(options?: { locateFile?: (name: string) => string }): Promise<Occt>
}
