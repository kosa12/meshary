## Notes

## occt-import-js (OpenCascade WASM) — LGPL-2.1

STEP and STP previews use `occt-import-js` 0.0.23 (https://github.com/kovacsv/occt-import-js), which bundles the OpenCascade Technology library compiled to WebAssembly. Meshary serves the unmodified `occt-import-js.wasm` from its own origin under `/assets/` and runs it in a browser worker. It is licensed under the GNU LGPL 2.1; the license texts are in `licenses/frontend/occt-import-js-0.0.23/` (`license.occt-import-js.txt` and `license.occt.txt`), and the complete source is available at the repository above. Replacing the library with a modified build only requires swapping the pinned dependency and rebuilding.

Distribution note: Meshary is intended for self-hosted homelab use. Anyone redistributing builds should keep this notice and the license files with the application.

Choices between licenses: Logback (EPL-1.0 or LGPL-2.1) is used under LGPL-2.1 and `jakarta.annotation-api` (EPL-2.0 or GPL-2.0 with Classpath Exception) under the GPL with the Classpath Exception, so everything combined into the executable is compatible with the AGPL-3.0. The Docker image also contains Debian packages (GPL and LGPL, sources available from Debian) and the GraalVM native-image runtime (GPL-2.0 with Classpath Exception).
