#!/usr/bin/env python3
"""Regenerates licenses/THIRD_PARTY.md and the other files in licenses/ from the packaged jar and the frontend's installed production packages.

Run after `mvn -DskipTests package` and `bun install` in frontend/:  python3 scripts/third_party.py
"""
import io, json, os, re, shutil, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JAR = ROOT / 'target' / 'Meshary-0.0.1.jar'
MODULES = ROOT / 'frontend' / 'node_modules'
OUT_DOC = ROOT / 'licenses' / 'THIRD_PARTY.md'
OUT_DIR = ROOT / 'licenses'
NOTE = ROOT / 'scripts' / 'third_party_notes.md'  # hand-written notes, copied into the generated file

# Licences that the jar metadata does not state, or that are offered as a choice. The licence recorded is the one Meshary
# (AGPL-3.0-or-later) relies on. Keyed by an artifact-file prefix.
CHOSEN = {
    'spring-': 'Apache-2.0', 'micrometer-': 'Apache-2.0', 'flyway-': 'Apache-2.0 (Flyway Community)',
    'reactive-streams-': 'MIT-0', 'HdrHistogram-': 'BSD-2-Clause (or CC0-1.0)',
    'logback-': 'LGPL-2.1 (chosen from EPL-1.0 / LGPL-2.1)', 'jakarta.annotation-api-': 'GPL-2.0 with Classpath Exception (chosen from EPL-2.0 / GPL-2.0-CPE)',
    'jspecify-': 'Apache-2.0', 'commons-logging-': 'Apache-2.0', 'tomcat-embed-': 'Apache-2.0', 'jooq-': 'Apache-2.0',
    'snakeyaml-': 'Apache-2.0', 'log4j-': 'Apache-2.0', 'r2dbc-spi-': 'Apache-2.0', 'jul-to-slf4j-': 'MIT', 'slf4j-api-': 'MIT',
}
NPM_CHOSEN = {'webgl-constants': 'MIT'}
LICENSE_FILE = re.compile(r'(^|/)(LICEN[CS]E|NOTICE|COPYING)[^/]*$', re.I)


def safe(name):
    return re.sub(r'[^A-Za-z0-9._@+-]', '_', name)


def backend():
    rows = []
    outer = zipfile.ZipFile(JAR)
    for entry in sorted(outer.namelist()):
        if not (entry.startswith('BOOT-INF/lib/') and entry.endswith('.jar')):
            continue
        file = entry.split('/')[-1]
        jar = zipfile.ZipFile(io.BytesIO(outer.read(entry)))
        stated = set()
        url = ''
        for n in jar.namelist():
            if n.startswith('META-INF/maven/') and n.endswith('/pom.xml'):
                pom = jar.read(n).decode('utf8', 'ignore')
                stated.update(' '.join(m.split()) for m in re.findall(r'<license>.*?<name>(.*?)</name>', pom, re.S))
                found = re.search(r'</parent>.*?<url>(.*?)</url>|<url>(https?://[^<]*)</url>', pom, re.S)
                url = url or next((g for g in (found.groups() if found else ()) if g), '')
        licence = next((v for k, v in CHOSEN.items() if file.startswith(k)), None) or '; '.join(sorted(stated)) or 'UNKNOWN'
        folder = OUT_DIR / 'backend' / safe(file[:-4])
        for n in jar.namelist():
            if LICENSE_FILE.search(n) and not n.endswith('/'):
                folder.mkdir(parents=True, exist_ok=True)
                (folder / safe(n.replace('META-INF/', ''))).write_bytes(jar.read(n))
        rows.append((file[:-4], licence, url))
    return rows


def frontend():
    top = json.loads((ROOT / 'frontend' / 'package.json').read_text())['dependencies']
    seen, stack = {}, list(top)
    while stack:
        name = stack.pop()
        if name in seen:
            continue
        path = MODULES / name / 'package.json'
        if not path.exists():
            seen[name] = None  # an optional peer dependency that is not installed and not shipped
            continue
        data = json.loads(path.read_text())
        seen[name] = data
        stack += [k for k in {**data.get('dependencies', {}), **data.get('peerDependencies', {})} if k not in seen]
    rows = []
    for name, data in sorted(seen.items()):
        if data is None:
            continue
        licence = NPM_CHOSEN.get(name) or data.get('license') or 'UNKNOWN'
        home = data.get('homepage') or (data.get('repository') or {}).get('url', '') if isinstance(data.get('repository'), dict) else data.get('homepage', '')
        folder = OUT_DIR / 'frontend' / safe(f"{name}-{data['version']}")
        # occt-import-js keeps the texts of its own and of OpenCascade's license in dist/.
        for f in [*(MODULES / name).iterdir(), *((MODULES / name / 'dist').glob('license*') if name == 'occt-import-js' else [])]:
            if f.is_file() and (LICENSE_FILE.search(f.name) or f.name.startswith('license.')):
                folder.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(f, folder / f.name)
        rows.append((f"{name}@{data['version']}", licence, home or ''))
    return rows


def table(rows):
    return '\n'.join(['| Component | Licence | Project |', '|---|---|---|'] + [f'| {n} | {l} | {u} |' for n, l, u in rows])


def main():
    shutil.rmtree(OUT_DIR, ignore_errors=True)
    OUT_DIR.mkdir()
    back, front = backend(), frontend()
    notes = NOTE.read_text() if NOTE.exists() else ''
    OUT_DOC.write_text(
        '# Third-party components\n\n'
        'Meshary is licensed under the GNU Affero General Public License, version 3 or later (see `LICENSE`). It includes the\n'
        'components below. Their license and notice files are in the `licenses/` folder (and under `/licenses` in the Docker image).\n'
        'Where a component offers a choice of licenses, the one marked "chosen" is the one Meshary relies on.\n\n'
        + notes + '\n## Backend (packaged in the executable)\n\n' + table(back)
        + '\n\n## Frontend (production dependencies, bundled into the web app where used)\n\n' + table(front) + '\n\n'
        'This file is generated by `scripts/third_party.py`; edit `scripts/third_party_notes.md` for the hand-written parts.\n')
    print(len(back), 'backend jars,', len(front), 'frontend packages; unknown:',
          [n for n, l, _ in back + front if 'UNKNOWN' in l])


main()
