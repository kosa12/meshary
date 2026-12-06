# Third-party components

Meshary is licensed under the GNU Affero General Public License, version 3 or later (see `LICENSE`). It includes the
components below. Their license and notice files are in the `licenses/` folder (and under `/licenses` in the Docker image).
Where a component offers a choice of licenses, the one marked "chosen" is the one Meshary relies on.

## Notes

## occt-import-js (OpenCascade WASM) — LGPL-2.1

STEP and STP previews use `occt-import-js` 0.0.23 (https://github.com/kovacsv/occt-import-js), which bundles the OpenCascade Technology library compiled to WebAssembly. Meshary serves the unmodified `occt-import-js.wasm` from its own origin under `/assets/` and runs it in a browser worker. It is licensed under the GNU LGPL 2.1; the license texts are in `licenses/frontend/occt-import-js-0.0.23/` (`license.occt-import-js.txt` and `license.occt.txt`), and the complete source is available at the repository above. Replacing the library with a modified build only requires swapping the pinned dependency and rebuilding.

Distribution note: Meshary is intended for self-hosted homelab use. Anyone redistributing builds should keep this notice and the license files with the application.

Choices between licenses: Logback (EPL-1.0 or LGPL-2.1) is used under LGPL-2.1 and `jakarta.annotation-api` (EPL-2.0 or GPL-2.0 with Classpath Exception) under the GPL with the Classpath Exception, so everything combined into the executable is compatible with the AGPL-3.0. The Docker image also contains Debian packages (GPL and LGPL, sources available from Debian) and the GraalVM native-image runtime (GPL-2.0 with Classpath Exception).

## Backend (packaged in the executable)

| Component | Licence | Project |
|---|---|---|
| HdrHistogram-2.2.2 | BSD-2-Clause (or CC0-1.0) | http://hdrhistogram.github.io/HdrHistogram/ |
| HikariCP-7.1.0 | The Apache Software License, Version 2.0 | https://github.com/brettwooldridge/HikariCP |
| commons-logging-1.4.0 | Apache-2.0 | https://commons.apache.org/proper/commons-logging/ |
| flyway-core-12.11.0 | Apache-2.0 (Flyway Community) |  |
| jackson-annotations-2.21 | The Apache Software License, Version 2.0 | https://www.apache.org/licenses/LICENSE-2.0.txt |
| jackson-core-3.1.8 | The Apache Software License, Version 2.0 | https://www.apache.org/licenses/LICENSE-2.0.txt |
| jackson-databind-3.1.8 | The Apache Software License, Version 2.0 | https://github.com/FasterXML/jackson |
| jakarta.annotation-api-3.0.0 | GPL-2.0 with Classpath Exception (chosen from EPL-2.0 / GPL-2.0-CPE) | https://projects.eclipse.org/projects/ee4j.ca |
| jooq-3.21.9 | Apache-2.0 | https://www.jooq.org/inc/LICENSE.txt |
| jspecify-1.0.1 | Apache-2.0 |  |
| jul-to-slf4j-2.0.20 | MIT | http://www.slf4j.org |
| log4j-api-2.26.1 | Apache-2.0 | https://logging.apache.org/log4j/2.x/ |
| log4j-to-slf4j-2.26.1 | Apache-2.0 | https://logging.apache.org/log4j/2.x/ |
| logback-classic-1.6.6 | LGPL-2.1 (chosen from EPL-1.0 / LGPL-2.1) |  |
| logback-core-1.6.6 | LGPL-2.1 (chosen from EPL-1.0 / LGPL-2.1) |  |
| micrometer-commons-1.18.0 | Apache-2.0 |  |
| micrometer-core-1.18.0 | Apache-2.0 |  |
| micrometer-jakarta9-1.18.0 | Apache-2.0 |  |
| micrometer-observation-1.18.0 | Apache-2.0 |  |
| pngj-2.1.0 | The Apache Software License, Version 2.0 | http://www.apache.org/licenses/LICENSE-2.0.txt |
| r2dbc-spi-1.0.0.RELEASE | Apache-2.0 | https://r2dbc.io/r2dbc-spi |
| reactive-streams-1.0.4 | MIT-0 |  |
| slf4j-api-2.0.20 | MIT | http://www.slf4j.org |
| snakeyaml-2.7 | Apache-2.0 | https://codeberg.org/snakeyaml/snakeyaml |
| spring-aop-7.1.0 | Apache-2.0 |  |
| spring-beans-7.1.0 | Apache-2.0 |  |
| spring-boot-4.2.0 | Apache-2.0 |  |
| spring-boot-actuator-4.2.0 | Apache-2.0 |  |
| spring-boot-actuator-autoconfigure-4.2.0 | Apache-2.0 |  |
| spring-boot-autoconfigure-4.2.0 | Apache-2.0 |  |
| spring-boot-flyway-4.2.0 | Apache-2.0 |  |
| spring-boot-health-4.2.0 | Apache-2.0 |  |
| spring-boot-http-converter-4.2.0 | Apache-2.0 |  |
| spring-boot-jackson-4.2.0 | Apache-2.0 |  |
| spring-boot-jarmode-tools-4.2.0 | Apache-2.0 |  |
| spring-boot-jdbc-4.2.0 | Apache-2.0 |  |
| spring-boot-jooq-4.2.0 | Apache-2.0 |  |
| spring-boot-micrometer-metrics-4.2.0 | Apache-2.0 |  |
| spring-boot-micrometer-observation-4.2.0 | Apache-2.0 |  |
| spring-boot-persistence-4.2.0 | Apache-2.0 |  |
| spring-boot-security-4.2.0 | Apache-2.0 |  |
| spring-boot-servlet-4.2.0 | Apache-2.0 |  |
| spring-boot-sql-4.2.0 | Apache-2.0 |  |
| spring-boot-tomcat-4.2.0 | Apache-2.0 |  |
| spring-boot-transaction-4.2.0 | Apache-2.0 |  |
| spring-boot-web-server-4.2.0 | Apache-2.0 |  |
| spring-boot-webmvc-4.2.0 | Apache-2.0 |  |
| spring-context-7.1.0 | Apache-2.0 |  |
| spring-core-7.1.0 | Apache-2.0 |  |
| spring-expression-7.1.0 | Apache-2.0 |  |
| spring-jdbc-7.1.0 | Apache-2.0 |  |
| spring-security-config-7.2.0 | Apache-2.0 |  |
| spring-security-core-7.2.0 | Apache-2.0 |  |
| spring-security-crypto-7.2.0 | Apache-2.0 |  |
| spring-security-web-7.2.0 | Apache-2.0 |  |
| spring-tx-7.1.0 | Apache-2.0 |  |
| spring-web-7.1.0 | Apache-2.0 |  |
| spring-webmvc-7.1.0 | Apache-2.0 |  |
| sqlite-jdbc-3.53.4.0 | The Apache Software License, Version 2.0 | https://github.com/xerial/sqlite-jdbc |
| tomcat-embed-core-11.0.27 | Apache-2.0 |  |
| tomcat-embed-el-11.0.27 | Apache-2.0 |  |
| tomcat-embed-websocket-11.0.27 | Apache-2.0 |  |

## Frontend (production dependencies, bundled into the web app where used)

| Component | Licence | Project |
|---|---|---|
| @babel/runtime@7.29.17 | MIT | https://babel.dev/docs/en/next/babel-runtime |
| @dimforge/rapier3d-compat@0.12.0 | Apache-2.0 | https://rapier.rs |
| @mediapipe/tasks-vision@0.10.17 | Apache-2.0 | http://mediapipe.dev |
| @monogrid/gainmap-js@3.7.4 | MIT | https://github.com/MONOGRID/gainmap-js#readme |
| @react-three/drei@10.7.9 | MIT | https://github.com/pmndrs/drei |
| @react-three/fiber@9.8.2 | MIT | https://github.com/pmndrs/react-three-fiber#readme |
| @tweenjs/tween.js@23.1.3 | MIT | https://github.com/tweenjs/tween.js |
| @types/draco3d@1.4.10 | MIT | https://github.com/DefinitelyTyped/DefinitelyTyped/tree/master/types/draco3d |
| @types/offscreencanvas@2019.7.3 | MIT | https://github.com/DefinitelyTyped/DefinitelyTyped/tree/master/types/offscreencanvas |
| @types/react@19.3.3 | MIT | https://github.com/DefinitelyTyped/DefinitelyTyped/tree/master/types/react |
| @types/react-reconciler@0.28.9 | MIT | https://github.com/DefinitelyTyped/DefinitelyTyped/tree/master/types/react-reconciler |
| @types/stats.js@0.17.4 | MIT | https://github.com/DefinitelyTyped/DefinitelyTyped/tree/master/types/stats.js |
| @types/three@0.187.0 | MIT | https://github.com/DefinitelyTyped/DefinitelyTyped/tree/master/types/three |
| @types/webxr@0.5.24 | MIT | https://github.com/DefinitelyTyped/DefinitelyTyped/tree/master/types/webxr |
| @use-gesture/core@10.3.1 | MIT | https://use-gesture.netlify.app |
| @use-gesture/react@10.3.1 | MIT | https://use-gesture.netlify.app |
| base64-js@1.5.1 | MIT | https://github.com/beatgammit/base64-js |
| bidi-js@1.1.0 | MIT | https://github.com/lojjic/bidi-js.git |
| buffer@6.0.3 | MIT | https://github.com/feross/buffer |
| camera-controls@3.1.2 | MIT |  |
| cross-env@7.0.3 | MIT | https://github.com/kentcdodds/cross-env#readme |
| cross-spawn@7.1.2 | MIT | https://github.com/moxystudio/node-cross-spawn |
| csstype@3.2.4 | MIT |  |
| detect-gpu@5.0.70 | MIT | https://github.com/pmndrs/detect-gpu#readme |
| draco3d@1.5.9 | Apache-2.0 | git+https://github.com/google/draco.git |
| fflate@0.8.3 | MIT | https://101arrowz.github.io/fflate |
| glsl-noise@0.0.0 | MIT | git://github.com/hughsk/glsl-noise.git |
| hls.js@1.7.4 | Apache-2.0 | https://github.com/video-dev/hls.js |
| ieee754@1.2.1 | BSD-3-Clause | git://github.com/feross/ieee754.git |
| immediate@3.0.6 | MIT | git://github.com/calvinmetcalf/immediate.git |
| is-promise@2.2.2 | MIT | https://github.com/then/is-promise.git |
| isexe@2.0.0 | ISC | https://github.com/isaacs/isexe#readme |
| its-fine@2.1.1 | MIT | https://github.com/pmndrs/its-fine |
| lie@3.3.0 | MIT | https://github.com/calvinmetcalf/lie.git |
| lucide-react@1.84.0 | ISC | https://lucide.dev |
| maath@0.10.8 | MIT |  |
| meshline@3.3.1 | MIT | https://github.com/pmndrs/meshline#readme |
| meshoptimizer@1.1.1 | MIT | https://github.com/zeux/meshoptimizer |
| occt-import-js@0.0.23 | LGPL-2.1 |  |
| path-key@3.1.1 | MIT |  |
| potpack@1.0.2 | ISC | https://mapbox.github.io/potpack/ |
| promise-worker-transferable@1.0.4 | Apache-2.0 | https://github.com/terikon/promise-worker-transferable#readme |
| react@19.3.1 | MIT | https://react.dev/ |
| react-dom@19.3.1 | MIT | https://react.dev/ |
| react-use-measure@2.1.7 | MIT | https://github.com/pmndrs/react-use-measure |
| require-from-string@2.0.2 | MIT |  |
| scheduler@0.28.0 | MIT | https://react.dev/ |
| shebang-command@2.0.0 | MIT |  |
| shebang-regex@3.0.0 | MIT |  |
| stats-gl@2.4.2 | MIT | https://github.com/RenaudRohlinger/stats-gl |
| stats.js@0.17.0 | MIT | https://github.com/mrdoob/stats.js |
| suspend-react@0.1.3 | MIT | https://github.com/pmndrs/suspend-react#readme |
| three@0.187.0 | MIT | https://threejs.org/ |
| three-mesh-bvh@0.8.3 | MIT | https://github.com/gkjohnson/three-mesh-bvh#readme |
| three-stdlib@2.36.1 | MIT | https://github.com/pmndrs/three-stdlib |
| troika-three-text@0.52.5 | MIT | https://github.com/protectwise/troika.git |
| troika-three-utils@0.52.5 | MIT | https://github.com/protectwise/troika.git |
| troika-worker-utils@0.52.0 | MIT | https://github.com/protectwise/troika.git |
| tunnel-rat@0.1.2 | MIT | https://github.com/pmndrs/tunnel-rat#readme |
| use-sync-external-store@1.7.0 | MIT | https://github.com/react/react.git |
| utility-types@3.11.0 | MIT | https://github.com/piotrwitek/utility-types |
| webgl-constants@1.1.1 | MIT |  |
| webgl-sdf-generator@1.1.1 | MIT | https://github.com/lojjic/webgl-sdf-generator.git |
| which@2.0.2 | ISC | git://github.com/isaacs/node-which.git |
| zustand@5.1.0 | MIT | https://github.com/pmndrs/zustand |

This file is generated by `scripts/third_party.py`; edit `scripts/third_party_notes.md` for the hand-written parts.
