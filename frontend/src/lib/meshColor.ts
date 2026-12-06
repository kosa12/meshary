import { createContext } from 'react'

export const DEFAULT_MESH_COLOR = '#fbfcfb'

/** The signed-in account's default preview colour; viewers start with it. */
export const MeshColorContext = createContext(DEFAULT_MESH_COLOR)
