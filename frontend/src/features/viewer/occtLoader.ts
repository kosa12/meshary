import occtimportjs from 'occt-import-js'
import wasmUrl from 'occt-import-js/dist/occt-import-js.wasm?url'

// The WASM binary is bundled and served from the application origin; nothing comes from a CDN.
export const loadOcct = () => occtimportjs({ locateFile: (name) => (name.endsWith('.wasm') ? wasmUrl : name) })
