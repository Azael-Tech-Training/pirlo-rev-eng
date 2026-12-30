# Android TV app — design & feasibility

Verdict: **Feasible, and implemented.** The native Android TV app lives in `android-tv/`
(Kotlin + Compose for TV + Media3/ExoPlayer) against the existing Go server and its JSON
endpoints (`/api/v1/events`, `/api/v1/resolve`). NitroUI is usable but is not a TV framework;
it would add work, not remove it.

## Implementation status

- UI follows the Azteca-style TV layout: left rail, featured hero, horizontal league rails,
  event detail with a horizontal signal rail, D-pad focus rings, and 5% overscan padding.
- Tabs: **Inicio** (hero + rails), **Agenda** (league filters + rails), **Ajustes** (server URL,
  default `https://streaming.alacranium.com`, and telemetry).
- Native playback maps `hls` → `/api/hls?u=...` with Media3 `HlsMediaSource`; `dash` → Media3
  DASH + ClearKey (`DefaultDrmSessionManager` + `LocalMediaDrmCallback` with W3C ClearKey JSON);
  `iframe` → full-screen WebView fallback with Back to return.
- Build: `cd android-tv && ./gradlew assembleDebug --no-daemon`; CI workflow
  `.github/workflows/android-tv.yml` uploads the `streaming-lab-android-tv-apk` artifact.

## What this project already gives a client

| Need | Current state | Notes |
| --- | --- | --- |
| HLS playback | `GET /api/hls?u=<manifest>` proxy, playlist URIs rewritten to itself, `Range` forwarded | `cmd/server/main.go:53`, `internal/handlers/handlers.go:154`, `internal/upstream/client.go:275` |
| DASH + ClearKey | Server resolves MPD + KID + Key (`ResolvedStream`) | `internal/upstream/client.go:135` — but exposed only via rendered HTML |
| Event/fixture list | JSON `/api/v1/events` (plus HTML `/home` and Datastar SSE `/api/events/view`) | Implemented |
| Resolved stream for a player | JSON `/api/v1/resolve?url=...` (plus rendered `templates/player.html`) | Implemented |

So the media path is largely done; the client-facing gap is **JSON**, not streaming.

### Two tiny backend additions

- `GET /api/v1/events` → fixtures JSON (wrap existing `Client.GetEvents`).
- `GET /api/v1/resolve?url=` → `{type, url, kid, key}` plus `hlsProxy` for HLS
  (wrap existing `Client.Resolve`).

Both reuse code that already exists; no upstream-logic changes.

## Playback: Media3/ExoPlayer covers both formats

Primary source: Android media3 docs.

- HLS: MPEG-TS and fMP4/CMAF, AES-128, live — all supported (`media3/exoplayer/hls`).
- DASH: supported; **ClearKey "cenc" is supported on API 21+ (DASH)** via `MediaDrm` +
  `DefaultDrmSessionManager`; keys can be supplied locally as W3C ClearKey JSON with
  `LocalMediaDrmCallback` (no license server needed) (`media3/exoplayer/drm`,
  `media3/exoplayer/supported-formats`).
- The app's DASH streams are ClearKey KID/key pairs, which maps exactly to that local-JSON path.
- HLS through `/api/hls` needs no DRM and plays as ordinary HLS.

This is the same content the web player already handles with Shaka + `drm.clearKeys`; Media3 is
the native equivalent.

## Android TV UI and D-pad

Primary source: `developer.android.com/media/media3/ui/androidtv` and the Compose for TV docs.

- TV apps must handle D-pad key events explicitly: delegate to `PlayerView.dispatchKeyEvent`
  (View) or use `PlayerSurface` + `Modifier.onPreviewKeyEvent` (Compose for TV).
- Jetpack Compose for TV (`androidx.tv.material3`) requires explicit initial focus via
  `FocusRequester`; it uses 2D spatial focus, not automatic focus.
- Media3 versions referenced in current docs: `1.9.0`/`1.11.1`.

This is first-class, well-documented TV work — not a research risk.

## NitroUI: what it is, and why it is not the TV answer

Primary source: `nitro-ui.com/docs` (Margelo + Callstack).

- Builds **native iOS (UIKit) and Android views** from React/TypeScript; renders synchronously
  on the main thread; Kotlin/Swift via Nitro v1; Android needs JDK 17, SDK 36, NDK 29, API 26+.
- Navigation (`nitro-ui-navigation`) = React Navigation router over **AndroidX Fragments**:
  stack, bottom tabs, split navigator — phone/tablet/foldable oriented.
- **No Android TV target, no Leanback, no D-pad/focus primitives, and no video component** in
  the docs. Video would require writing a Kotlin Nitro module wrapping Media3/ExoPlayer (as
  `react-native-nitro-video` does for React Native).
- You would still implement TV focus navigation by hand, plus a custom native player module.

Net: NitroUI gives React ergonomics and native Android views, but it does **not** provide the two
hard parts (TV focus, TV video). For a TV app it is more work and less proven than Compose for TV.

## Options

| Option | TV D-pad | HLS | DASH+ClearKey | Reuse | Verdict |
| --- | --- | --- | --- | --- | --- |
| A. Compose for TV + Media3 | Native, documented | Yes | Yes (local ClearKey JSON) | New Kotlin app + 2 JSON endpoints | **Recommended** |
| B. NitroUI + custom Nitro Media3 module | Must hand-roll | Via module | Via module | Reuse TS, but TV is unproven | Possible, not advised |
| C. Android TV WebView shell → existing site | Poor focus in WebView | hls.js/MSE | **ClearKey EME unreliable in WebView**; hls.js ClearKey is incomplete | Fastest | Low quality for TV |

WebView caveat (primary sources): hls.js states ClearKey is incomplete ("no way to supply
key ID/key value pairs to the EME controller"); Android WebView D-pad focus is not TV-grade.

## Recommended shape

```
AndroidTV/
├── app/                     # Compose for TV (androidx.tv.material3)
│   ├── ui/                  # FocusRequester-driven rows/cards, initial focus per screen
│   └── play/                # PlayerSurface + Media3 ExoPlayer + onPreviewKeyEvent
├── data/                    # Retrofit/OkHttp → Go server
│   ├── /api/events          # fixtures JSON
│   ├── /api/resolve?url=    # {type,url,kid,key}
│   └── /api/hls?u=          # HLS proxy consumed directly by Media3
└── di/
```

Playback mapping:
- HLS → `MediaItem.fromUri("http://<server>/api/hls?u=...")`.
- DASH+ClearKey → `MediaItem.DrmConfiguration` (ClearKey UUID) + `LocalMediaDrmCallback` with
  `{"keys":[{"kty":"oct","k":"<base64url-key>","kid":"<base64url-kid>"}]}`.

## Risks / open questions

- Server reachability from the TV box on the LAN; the Go server must be reachable (not just
  localhost). If bundled on-device, Go would need to run natively on Android (extra work) —
  assume a LAN server for v1.
- Android TV device API levels: Media3 video needs API 23+ (all current Google TV devices meet
  this); Compose for TV min is lower.
- Live HLS latency from the proxy is whatever the upstream playlist dictates.

## Sources

- NitroUI overview / installation / navigation / native modules / layout:
  https://nitro-ui.com/docs , /docs/installation , /docs/navigation , /docs/native-modules , /docs/layout-engine
- Media3 Android TV (D-pad):
  https://developer.android.com/media/media3/ui/androidtv
- Media3 DRM (ClearKey table, local JSON):
  https://developer.android.com/media/media3/exoplayer/drm
- Media3 supported formats / HLS / DASH:
  https://developer.android.com/media/media3/exoplayer/supported-formats ,
  /exoplayer/hls , /exoplayer/dash
- Compose for TV focus/D-pad:
  https://developer.android.com/agents/skills/tv/leanback-to-compose-tv-migration/skill
- hls.js ClearKey limitation:
  https://github.com/video-dev/hls.js/
- Local ClearKey JSON (Media3 sample):
  https://github.com/halilozel1903/ExoPlayerDrm
