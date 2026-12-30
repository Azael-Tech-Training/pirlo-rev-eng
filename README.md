# Streaming Lab — live streaming experiment (Go + Datastar)

An experimental app to explore live-streaming tooling: upstream fixture parsing,
HLS proxying, ClearKey DASH playback in the browser, and Datastar SSE-driven UI.
It is inspired by Pirlo TV's UX, but it is **not** a replica, mirror, or affiliate
of Pirlo TV or Tarjetaroja — just a learning playground.

- Production: https://streaming.alacranium.com
- Data source: https://tarjetaroja.com.pk/en (public fixture listing)
- Stack: Go 1.24 + Datastar + Shaka Player / hls.js + Coolify

## What this experiment explores

- Parsing the fixtures JSON embedded in the upstream Next.js page.
- A Go proxy for HLS manifests/segments (`/api/hls`) that handles hotlink
  protection and short-lived tokens.
- Decoding an XOR-obfuscated player script to extract DASH + ClearKey info and
  playing it natively with Shaka Player.
- Playing resolved HLS feeds with hls.js, with an iframe fallback.
- Datastar SSE patches for refreshing the agenda without a full page reload.
- A TV-first UI (left rail, hero, horizontal rails/cards, focus rings) shared
  visually with a native Android TV client built with Compose for TV + Media3.
- Shipping a small single-binary Go app through GHCR, Coolify, Pulumi, and
  GitHub Actions.

## How the upstream site works

- **`GET /en`** — server-rendered Next.js page. The RSC flight payload embeds a
  `"fixtures":[...]` JSON array (quotes escaped as `\"`) with every match:
  ```json
  {"categoryName":"Copa Mundial Sub-17","teamA":"Costa Rica","teamB":"Brasil",
   "time":"09:00","players":[{"name":"DSports +","url":"https://tvf90.com/1.php?stream=dsportsplus"}]}
  ```
  Each match has one or more **players** (feeds) pointing at player pages
  (`tvf90.com/N.php?stream=...`, `tv-90.com/drm/...`).
- **Player pages** embed the actual stream (e.g. `tvf90.com/1.php` → `/5.php` → player).

## App endpoints

- **`GET /home`** — parses the embedded fixtures JSON and lists every match with
  its league, time and **all signal options** as in-platform play buttons.
- **`GET /eventos?url=<player URL>`** — resolves and plays the selected feed
  in-platform (DASH + ClearKey, HLS, or iframe fallback).
- **`GET /api/events/view?refresh=1`** — Datastar SSE refresh of the agenda.
- **`GET /api/v1/events`** — fixtures JSON API for TV/desktop clients.
- **`GET /api/v1/resolve?url=...`** — resolved stream JSON API.
- **`GET /api/hls?u=<manifest>`** — HLS proxy.
- **`GET /health`** / **`GET /healthz`** — health checks.

## Run

```bash
go run ./cmd/server          # http://localhost:8090
```

| Flag | Env | Default |
| --- | --- | --- |
| `-addr` | `ADDR` | `:8090` |
| `-home-url` | `HOME_URL` | `https://tarjetaroja.com.pk/en` |
| `-cache-ttl` | `CACHE_TTL` | `60s` |
| `-upstream-timeout` | `UPSTREAM_TIMEOUT` | `15s` |

## Android TV app

The `android-tv/` module is a native Android TV app (Kotlin + Compose for TV +
Media3/ExoPlayer) styled after the same dark purple/green/yellow TV-first
layout as the web UI: left rail, featured hero, horizontal league rails, event
detail with a signal rail, and D-pad focus rings.

- Screens: **Inicio** (hero + league rails), **Agenda** (league filter + rails),
  **Ajustes** (server URL, default `https://streaming.alacranium.com`, and
  session telemetry).
- Playback: HLS through `/api/hls?u=...`, DASH + ClearKey via Media3
  `DefaultDrmSessionManager` + `LocalMediaDrmCallback`, and a WebView fallback
  for `iframe` signals.
- Data comes from `/api/v1/events` and `/api/v1/resolve?url=...`; the server
  URL is editable in Ajustes for LAN or local testing.

Build locally (JDK 17 + Android SDK):

```bash
cd android-tv
./gradlew assembleDebug --no-daemon
# APK: android-tv/app/build/outputs/apk/debug/app-debug.apk
```

GitHub Actions builds the APK on pushes touching `android-tv/**` and uploads it
as the `streaming-lab-android-tv-apk` artifact
(`.github/workflows/android-tv.yml`).

## ClearKey DASH feeds (`tv-90.com/drm/*.php`)

Those player pages load `cdn.bitmovin.com/player/web/8/bitmovinplayer.js` and run an
**XOR-obfuscated** inline script (`_p="<base64>", _k=22`; each byte is
`base64[i] ^ ((k+i)&255)`). Decoding it reveals the real stream:

```js
// hostname guard: location.hostname must be "tv-90.com"
var u = "https://bia-cf.live.pv-cdn.net/.../cenc.mpd";     // DASH manifest
var i = "1223d5105392cabf1bb9c2c1fdf6539a";                // ClearKey key id
var k = "340b409f4b8f78a343e0363a7938df38";                // ClearKey key
// it also intercepts XHR to licensing.bitmovin.com and returns a fake license
new bitmovin.player.Player(...).load({dash:u, drm:{clearkey:[{keyId:i,key:k}]}});
```

The experiment decodes that script (`parseBitmovinDASH`) and the player page
plays the MPD **natively with Shaka Player + ClearKey** — no Bitmovin dependency
or license request.

The `tvf90.com` feeds embed Clappr/CDNPEER with an HLS (`m3u8`) URL; the server
follows the iframe (`/1.php → /5.php`) and plays it natively with hls.js. If a
CDN node rejects the request (they rotate and some return 403), the player falls
back to embedding the original source page.

Resolved stream types: `dash` (MPD + ClearKey), `hls` (m3u8), `iframe` (fallback).

### HLS proxy

The upstream CDN mints short-lived, IP-bound tokens and rejects browser-origin
requests (hotlink protection), which surfaced as `403`/`404` on the `m3u8`.
All HLS goes through `GET /api/hls?u=<manifest>`:

- the server fetches with browser headers from its own IP (matching the token),
- on `403`/`404` it re-hits the player page to mint a fresh token and retries,
- playlists are rewritten so segments/key URIs also flow through `/api/hls`,
- segments are streamed straight through with their original content type.

If a channel is genuinely offline the CDN returns `404` even after re-minting
the token; the proxy answers `404` and the player shows
"canal no disponible (fuera de línea o señal rechazada)" instead of silently
falling back to the CDN (whose direct fetch would just `403`).

## Deploy

Deployed to Coolify at **https://streaming.alacranium.com** via Pulumi (`infra/`) and GitHub Actions (`.github/workflows/deploy.yml`). See [docs/deployment.md](docs/deployment.md) for architecture, secrets, and operational notes.

## Disclaimer

This is a personal experiment for learning about streaming protocols, reverse
engineering, and deployment tooling. It is not affiliated with or endorsed by
Pirlo TV or Tarjetaroja, and it is not intended as a replacement for their
services. Streams and data belong to their respective owners.
