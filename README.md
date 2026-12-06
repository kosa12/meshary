<h1>
  <img src="frontend/public/favicon.svg" alt="" width="48" height="48" align="absmiddle">
  Meshary
</h1>

A self-hosted library for your 3D-printable models. Keep every model, its files and its revisions in one place on your own
machine, find them again, and preview them in the browser.

> **Status: pre-release (0.0.3).**

## What it does

- **Models with several files.** Upload STL, OBJ, 3MF and STEP files, plus PDFs, text, Markdown and images, to one model.
  Choose files or a whole folder, or drop files onto a model; the folder structure is kept.
- **3D preview in the browser.** Rotate, zoom and inspect STL, OBJ, 3MF and STEP files, with their size and triangle count.
  Thumbnails are generated for you. Everything is rendered by your browser; the server never processes your geometry.
- **Revisions.** Publish a draft as a numbered revision that can no longer change, start a new draft from any revision, and
  download any earlier revision.
- **Find things.** Collections, tags, favorites, full-text search and filters by format.
- **Bulk import** from a folder, and bulk actions on many models at once.
- **Several people on one server.** Each person has their own private library. An administrator manages accounts, sets
  upload limits, permitted file types and per-person storage quotas, and sees storage totals.
- **Light and dark theme**, remembered per browser.

One program, one container, one SQLite database. No external database, cache or message queue.

## Install with Docker

You need Docker with Compose. Create a folder for Meshary and put this in a file named `compose.yaml`:

```yaml
services:
  meshary:
    image: ghcr.io/kosa12/meshary:latest
    ports:
      # Reachable from this machine only. To reach it from other devices on your network, use "8686:8080".
      - "127.0.0.1:8686:8080"
    environment:
      # Set to "true" once Meshary is served over HTTPS (see below); keep "false" for plain http://localhost:8686.
      MESHARY_SECURE_COOKIES: "false"
    volumes:
      - meshary-data:/data     # database and thumbnails
      - meshary-files:/files   # your uploaded model files
      - meshary-backups:/backups   # where backups are written (see Backups)
    restart: unless-stopped
    stop_grace_period: 30s

volumes:
  meshary-data:
  meshary-files:
  meshary-backups:
```

Then start it. Docker downloads the image the first time:

```bash
docker compose up -d
```

To download the image on its own, for example to check that your machine can reach it:

```bash
docker pull ghcr.io/kosa12/meshary:latest
```

Open <http://localhost:8686>. The first screen creates the administrator account; after that, sign in.

To update, run `docker compose pull && docker compose up -d`. Your data stays in the volumes. To stay on a known version, replace
`latest` with a version tag.

The volumes hold:

| Volume | Container path | What is in it |
|---|---|---|
| `meshary-data` | `/data` | the database, thumbnails and an instance lock |
| `meshary-files` | `/files` | your uploaded model files |
| `meshary-backups` | `/backups` | backups, once you choose this folder in Settings |

To keep the model files on another disk, replace the second volume with a folder on that disk, for example
`/mnt/big-disk/models:/files`. The folder must already exist and be writable by user id **10001** (the user Meshary runs as):
`sudo chown 10001:10001 /mnt/big-disk/models`.

### Backups

An administrator sets the backup folder in **Settings → Backups** (for the example above, `/backups`) and clicks **Back up now**.
Meshary creates the folder if it is missing and keeps its backups in a `meshary` folder inside it, so `/backups` becomes
`/backups/meshary` and nothing else in your folder is touched. Each backup is a folder named `meshary-backup-<date>-<time>` with a consistent copy of the database, every file the library uses, the
thumbnails and a `manifest.json`. A backup is built under a temporary name and renamed when it is complete, so an unfinished one is
never listed. Files that did not change since the previous backup are hard-linked, so extra backups on the same disk take little
extra space; delete an old backup folder whenever you like.

Backups can run by themselves. In **Settings → Backups → Schedule and retention**, switch on **Back up automatically** and enter a
cron expression: minute, hour, day of month, month, day of week. For example `0 3 * * *` is every day at 03:00, `30 2 * * 0` every
Sunday at 02:30, and `@daily` is midnight. Scheduled backups are off until you turn them on. Times use the server's time zone, which is
UTC in Docker unless you set the `TZ` environment variable (for example `TZ: Europe/Budapest`). Backups must be at least 15 minutes
apart, and a run missed while Meshary was stopped is not made up. **Keep the newest** deletes older complete backups after each new
one (leave it empty to keep everything); a backup that had to leave files out never deletes older ones.

A backup on the same disk as your data does not protect you from that disk failing. Replace the `meshary-backups` volume with a folder
on another disk, for example `/mnt/backup-disk/meshary:/backups`, which must exist and be writable by user id **10001**.

To restore, open **Settings → Backups**, click **Restore…** next to a backup and type `RESTORE`. Meshary first checks the whole backup:
its manifest, the database's integrity, that it is not from a newer Meshary, and the size and SHA-256 of every stored file. If anything
is wrong it says so and changes nothing. If the backup is sound, Meshary **stops itself**, and the restore is applied when it starts again
(Docker's `restart: unless-stopped` does that by itself; otherwise start it yourself). Everything added since the backup disappears from the
library and everyone is signed out. Nothing is deleted: the database and thumbnails that were replaced are moved to
`restore-previous/<date>-<time>/` inside the data volume, and stored files are only ever added. Delete `restore-previous` by hand when you are
happy. After the restart, Settings → Backups says how the restore ended.

Restoring needs the backup to be in the folder that is currently set. To restore onto a new machine, set up Meshary there, put your
backup folders inside a `meshary` folder on that machine, choose its parent in Settings → Backups, and restore. Before the first restore on a brand-new install, create the
administrator account so you can sign in; it is replaced by the accounts in the backup.

### Behind a proxy, a tunnel or Tailscale

Meshary listens on port 8080 inside its container. The `127.0.0.1:8686:8080` line above publishes it on this machine only, so
nothing on your network can reach it until you decide to expose it. Pick the shape that matches your setup:

- **A proxy or tunnel container in the same compose file** (Nginx Proxy Manager, Traefik, Caddy, `cloudflared`): remove the
  `ports:` lines from Meshary and point the proxy at `http://meshary:8080`. Both containers must share a network, which they
  do by default inside one compose file.
- **A proxy, tunnel or Tailscale on the machine itself** (for example `tailscale serve`, or Nginx installed on the host):
  keep the `127.0.0.1:8686:8080` line and forward to `http://127.0.0.1:8686`.
- **Straight from your network, no proxy:** change the line to `"8686:8080"`. Use this only on a network you trust, and not
  over the internet.

When Meshary is served over HTTPS (a proxy, Cloudflare or `tailscale serve --https`), add to `environment`:

- `MESHARY_SECURE_COOKIES: "true"`, so sign-in cookies are only sent over HTTPS (keep it `"false"` when you open
  `http://localhost:8686`, or sign-in will not work);
- `MESHARY_FORWARD_HEADERS: native`, if the proxy sits on a private address, so Meshary sees real client addresses.

Do not expose Meshary over plain HTTP outside your home network.

## Settings

Set these as environment variables.

| Variable | Default | Meaning |
|---|---|---|
| `MESHARY_DATA_DIR` | `/data` | Database, thumbnails and lock file. Only one Meshary may use a directory at a time. |
| `MESHARY_FILES_DIR` | `<data dir>/models` | Where uploaded files are stored. Must be an absolute path to an existing, writable directory, or Meshary refuses to start. |
| `MESHARY_SECURE_COOKIES` | `false` | Send cookies only over HTTPS. |
| `MESHARY_FORWARD_HEADERS` | `none` | `native` trusts `X-Forwarded-*` headers from proxies on private addresses. |
| `MESHARY_MAX_BLOB_BYTES` | `268435456` | Largest single upload (256 MiB). Administrators can lower it in Settings, never raise it. |
| `MESHARY_SESSION_TTL` | `180d` | How long a sign-in lasts, counted from signing in. After a restart or a closed browser you stay signed in until then. |

Administrators also set upload limits, permitted file types and storage quotas in **Settings**. The page shows where the
files are stored; to move them, stop Meshary, copy the contents of the old files folder to the new one, change
`MESHARY_FILES_DIR` and start it again. Meshary never moves or deletes files by itself, except that **Settings → Storage →
Clean up unused files** (also run daily) removes stored files that no model uses any more and that were last used over an
hour ago.

## Limits worth knowing

- 3D preview happens in your browser and very large files may be refused. STEP previews are approximations of the CAD
  surfaces, and 3MF previews show geometry only, not colors, materials or print settings.
- Printer integrations, filament tracking, print history, public sharing and importing from other sites are not part of
  Meshary.
- One server, one instance: it is not built to run as several copies against the same data.

## Roadmap

Planned, in no fixed order:

- **ARM64 image:** a build for Raspberry Pi and Apple-silicon machines, next to the AMD64 one.
- **Resource measurements:** memory use under heavy uploads and previews, to confirm the 512 MiB budget.
- **Your devices:** a list of the places you are signed in, with the option to sign one out.

## License

Meshary is free software under the **GNU Affero General Public License, version 3 or later** (see [LICENSE](LICENSE)). If you
run a modified version as a network service, the AGPL requires you to offer its source code to the people who use it.

The components Meshary includes, and their licenses, are listed in [licenses/THIRD_PARTY.md](licenses/THIRD_PARTY.md); their
license files are in [licenses/](licenses/) and in `/licenses` inside the Docker image.
