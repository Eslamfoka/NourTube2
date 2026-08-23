# NourTube Desktop

A **Compose Multiplatform (JVM)** desktop build of NourTube — a **separate project** from the Android
app. It shares no Gradle build with `../app`, so nothing here can affect the APK source.

Status: **feature-complete**, and as of **v1.15.0** carrying the phone's failure vocabulary.

What's in:
- **Nour TV / IPTV** — Xtream sign-in → live **categories + channels**, **search**, **play** (bundled libVLC).
- **Movies + Series** — the VOD halves of the same account.
- **YouTube** — Home (Trending), the owner's bundled Subscriptions, and Search, via NewPipeExtractor.
  **Plays up to 2160p** (see *Adaptive playback* below).
- **TikTok**, **Downloads** (serial queue), **Library** (favourites), **VPN** (VPN Gate + import
  `.ovpn`, drives Windows `openvpn.exe`), **Browser** (embedded Chromium via KCEF), **QR Share**,
  **Settings**.
- **Auto-login + persistence** — IPTV login + favourites saved to `~/.nourtube-desktop/`.
- **personal + shared** flavors, **portable app-image + `.msi`** packaging.

**Dropped on desktop:** WhatsApp saver (no phone folders / accessibility).

## Adaptive playback — why the desktop beats the phone here

YouTube stopped publishing progressive-**muxed** streams (picture and sound in one file) above 720p
years ago, and usually offers only 360p. The phone is limited to those, because that is what its
`NewPipeStreamResolver` can hand to Media3.

libVLC can open a **video-only** track and a **separate audio** track as one item via
`:input-slave=`, so the desktop resolves the adaptive pair and plays it — measured live at **2160p,
starting on 1080p**, on a video where the muxed ceiling was 360p. If no usable pair exists, or VLC
errors on the attempt, it falls back to the best muxed stream, which is exactly the old behaviour.

Playback starts at 1080p rather than the maximum on purpose: libVLC decodes in software here, and
starting every video at 4K would trade "it plays" for "it stutters". Higher qualities are one click
away in the player's quality selector.

## Shared source from the Android modules — DO NOT break these files

Two Gradle `Copy` tasks in `build.gradle.kts` compile Kotlin **straight out of the Android modules**
rather than duplicating it:

| Task | Files | Why shared |
|---|---|---|
| `qrCodecSources` | `FountainCode`, `FountainDecoder`, `FrameFormat`, `WifiTransferClient` | Sender and receiver must derive byte-identical blocks; drift fails *silently* |
| `sharedCoreSources` | `NetworkFailure`, `VpnState`, `AppResult`, `AppError`, `Stream`, `StreamOptions`, `ExtractionFailureClassification`, `StreamSelection` | These decide what the app *tells you* when something breaks. Two copies would drift, and the wrong one would not announce itself |

**Every file in those lists must stay pure Kotlin.** An `android.*` import in any of them breaks this
build. `sharedCoreTestSources` additionally compiles the Android modules' own tests for those files
(`NetworkFailureTest`, `ExtractionFailureClassificationTest`, `StreamSelectionTest` — 54 tests) and
runs them here **unchanged**, which is what keeps "the two platforms cannot disagree" a fact rather
than a comment.

## Tests

```
./gradlew.bat test            # 86 offline unit tests (54 inherited from Android + 32 desktop)
./gradlew.bat runSmokeTest    # live: IPTV, YouTube resolution, TikTok, VPN Gate, download queue
```

`runSmokeTest` asserts the resolved YouTube height is **above 360** and that a bad video id produces
a classified failure rather than an empty list. It hits the real network, so it reports on the day's
conditions; `test` is deterministic and offline.

Other live diagnostics: `runExtractDiag`, `runVpnRoutingDiag`, `runWifiTest`, `runVpnTest`.

## Requirements
- JDK 17 (build). The packaged app bundles its own runtime — end users need **no Java**.
- **No VLC install needed.** libVLC's runtime is bundled from `vlc-runtime/` (gitignored, ~145 MB,
  fetched by `scripts/fetch-vlc.sh`) and packaged next to the app.

## Build & run (from this `desktop/` folder)
```
./gradlew.bat run                        # run personal (owner) build
./gradlew.bat run -Pflavor=shared        # run shared (handed-out) build
./gradlew.bat compileKotlin              # just compile
```

## Package
```
./gradlew.bat createDistributable                 # PORTABLE, no-install app image (personal)
./gradlew.bat createDistributable -Pflavor=shared # portable shared build
./gradlew.bat packageMsi                          # Windows .msi installer (personal)
```
Portable output: `build/compose/binaries/main/app/<name>/<name>.exe` — a self-contained folder
(~165 MB, bundled JRE). Zip it and run the `.exe` on any Windows PC; nothing to install.

Note: `createDistributable` overwrites the app-image folder each run, so build one flavor, copy the
folder aside, then build the other if you want both at once.

## Flavors
`-Pflavor=shared` selects the handed-out build; default is `personal` (owner). The choice is baked
into a generated `BuildFlavor` constant — the desktop equivalent of the Android product flavors.
