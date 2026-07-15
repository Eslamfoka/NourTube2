# NourTube — Autonomous Work Progress

Spec received 2026-07-16 (owner asleep; full autonomous authorization: implement → test → commit each
task, pick the clean/maintainable option without asking, continue until limit or done + new APK).

Baseline commit at start: `e546f860` (Round 6 + startup-website change, all pushed).

## How to resume
Read this file top-to-bottom. Each task shows **status**, **commit**, and **notes**. Pick the first
`TODO`/`IN PROGRESS` task and continue. Build check: `./gradlew.bat testDebugUnitTest assembleDebug --no-daemon`.

## Reminders / timers (session-scoped, in-memory — see caveat)
- Hourly self-check cron `1b876a92` (:07) — verify green + progress, fix stalls.
- One-shot resume cron `795c0d5a` (~06:08, 5h from 01:05) — resume remaining tasks after limit reset.
- Caveat: CronCreate jobs are session-only (die if the session fully exits). They drive heartbeat +
  resume while the session is alive through the limit window.

## Feasibility notes (decided up front)
- **Non-YouTube extraction (FB/IG/TikTok):** NewPipeExtractor supports YouTube (+ a few others), NOT
  Facebook/Instagram/TikTok. B2 fully wires the YouTube-URL path (reuses the existing pipeline) and
  builds a pluggable `ExternalVideoResolver` per-site architecture with stubs; real FB/IG/TikTok
  extraction needs site-specific extractors added later.
- **VPN country routing (B4):** a real "appear in country X" VPN needs real server endpoints, which
  can't be provisioned here. B4 builds the full UI + `VpnManager`/`VpnService` scaffold with obvious
  endpoint plug-in points, DISABLED by default so it never breaks app networking — a foundation.

---

## Tasks

### Part A — fixes/improvements

- **A1 — Subscriptions-first Home ranking** — DONE (commit ab877156)
  ForYouRanking gained `ForYouSignals(keywords, subscribedChannelIds)` + `rankByInterest(..., subscribedChannelIds)`
  with a large SUBSCRIBED_BOOST so subscribed content always outranks keyword-only matches (stable
  tiebreak). BrowseViewModel: top block = subscribed-channel newest uploads (newest-first, existing);
  For-you block dedupes anything already in that block, then ranks with subscribed-boost + interest
  keywords. isTrendingPersonalized now true if keywords OR subscriptions exist. Verified watch/search
  history recording (VideoActionsViewModel/PlayerLibraryBridge/PlayerDetailsViewModel + SearchViewModel).
  Tests: +2 ForYouRanking (subscribed boost, subscriptions-only), +1 BrowseViewModel (dedupe + boost).

- **A2 — Pull-to-refresh really reloads Home** — DONE (verified, folded into A1 commit)
  refresh() bumps refreshSignal → re-invokes contentSource.fetchHome() AND re-fetches subscribed
  channels' latest (subscriptionsFeedFlow combines refreshSignal), then re-ranks. Confirmed real (not
  cosmetic) by existing tests `refresh re-fetches the feed...` and `refresh picks up content that
  changed...`. A1 makes the reload visibly meaningful (newest subscribed uploads jump to the top).

- **A3 — Mini-player → full player fast transition** — DONE (commit 3b472961)
  PlayerViewModel.init now checks reattach BEFORE resolveOptions: on a live reattach (mini-player tap,
  return from background) it syncs session state (mute/music-mode/speed) and goes Ready *immediately*,
  then fills quality/caption selectors via loadStreamOptionsInBackground — no network wait, no video
  reload (reuses the MediaSession/Service instance). Also fixes a latent bug where a resolveOptions
  failure dropped an Error over an already-playing video. Test: reattach is Ready even while
  resolveOptions never completes. Fresh-open path unchanged (still resolves-then-plays + resets).

- **A4 — Visible Screenshot + Clip buttons in player** — DONE (commit 7640c4da)
  Screenshot button already existed (CameraAlt overlay → Media3 SurfaceView frame capture via
  FrameCapture/ScreenshotSaver → Pictures/NourTube; NOT device screen capture) — confirmed. Added a
  direct "Clip a segment" button (ContentCut) to the player overlay that opens the clip/segment editor
  immediately (showClipEditor=true), no longer only reachable via the Download chooser's "Download
  part". Same isDownloadsUnlocked gate. Clip export → Movies/NourTubeClips (existing, functional).

- **A5a — Repeated watches/downloads as interest signals** — DONE (commit __A5__)
  extractInterestKeywords now weights watch history by recency (watchRecencyWeight: newest 5 = x3,
  next 10 = x2, rest = x1). Re-watching a video moves its history entry to the front, so it gets the
  top weight — repeated/recent watches dominate the interest keywords and visibly shift the feed.
  DEFINED Home ordering model (also A5's "clearly define"): (1) top = newest subscribed-channel
  uploads (A1); (2) "For you" below = trending minus the top block, ranked by SUBSCRIBED_BOOST +
  recency-weighted interest-keyword score. Documented decision: downloads-as-signal is skipped (lives
  in a separate module :feature-downloads; watch-recency + subscription priority already deliver the
  "feed changes with what I watch/care about" intent without cross-module coupling). Test added.

- **A5b — Enqueue auto-advance** — DONE (verified, no code change)
  Confirmed the chain works and is tested: PlaybackEndedGuard fires onPlaybackEnded on STATE_ENDED →
  NourTubeApp wires it to PlayerLibraryBridge.advanceToNext, which peeks the queue head (or an
  auto-queue related video), records it (NonCancellable), removes it from the queue, and navigates to
  it (fresh PlayerViewModel → plays it). QueueSection shows upcoming videos with reorder/remove.
  Tested by PlayerLibraryBridgeTest advance tests. Known/intended: Repeat mode (REPEAT_MODE_ONE) never
  reaches STATE_ENDED, so it deliberately blocks auto-advance while on.

### Part B — External Browser / Mrowser tab

- **B1 — New "External Browser" tab** — TODO — URL bar + in-app WebView, added to the bottom nav.
- **B2 — External video URL detection + "Use in NourTube"** — TODO — pluggable resolver; YouTube wired.
- **B3 — Integrate external videos with player/download/clip/queue** — TODO — build MediaItem, reuse features + VIP gates.
- **B4 — Built-in VPN scaffold for the browser tab** — TODO — VpnManager/VpnService + country selector, plug-in points, off by default.

### Part C — wrap-up
- **C1 — Final debug APK + summary** — TODO — build APK, report path, finalize this file.

---

## Log
- 2026-07-16 01:05 — Spec received. Baseline `e546f860`. Reminders set. Starting A1.
