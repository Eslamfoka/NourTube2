# NourTube2 - UI/UX and risk issues (from review of Eslamfoka/nourtube, Dec 2 2026)

Status key: [ ] open, [~] in progress, [x] done

Priority: IPTV credential issues first, then items 1 and 2, then Settings/Services consistency.

## Security / risk
- [x] R1. "Backup my data" writes the IPTV login in a plain file in Downloads.
- [ ] R2. (only the `shared` flavor bundles a line; the personal build has none; owner decision) IPTV login is embedded in the shared build.
- [x] R3. (already fixed upstream in v1.9.5 per HANDOFF.md) Deadlock flagged earlier.
- [ ] R4. (VPN never observed connecting on a device; needs real-device testing, no code change possible here) Unobserved VPN flagged earlier.

## UI/UX
- [x] 1. Subscriptions: loading spinner overlaps the Kids Mode text; text truncated.
- [x] 2. Home: view count bidi bug ("Elhistery _ 48 - K views", should read 48K); mixed RTL/LTR in one line.
- [x] 3. Library: Recent item shows raw id "ext_11b2d0979b6f", 00:00, no thumbnail.
- [x] 4a. Live TV: greeting shows the raw IPTV username as the name.
- [x] 4b. Live TV: "What do you want to watch tonight" shown at 1pm (time-aware text).
- [x] 4c. "Last updated: never" on Live/Movies/Series.
- [x] 4d. Expiration line cut off by the bottom bar.
- [x] 4e. "LIVE WITH" label truncated.
- [~] 5. Videos tab: mostly empty space; header icons without labels; duplicate search (icon plus bar).
- [~] 6. Bottom bar: 7 tabs crowded, "Services" touches the edge, red N behind icons unclear.
- [~] 7. English UI with Arabic content; no Arabic-tuned font; only 3 text styles.
- [x] 8. Browser Top Sites: first tile has no icon.
- [x] 9a. Services cards grey-violet, not brand red/gold.
- [x] 9b. Settings: plain red text rows, no icons/dividers/grouping; oversized Theme radio spacing.
- [x] 9c. Report a problem / Share by QR / Share NourTube / Check for updates duplicated in Services and Settings.
- [ ] 11a. Cinema sections ignore Light theme (two looks).
- [~] 11b. Language switch keeps old RTL/LTR until restart.
- [ ] 11c. Nour TV still on Welcome screen.

## Added from build-2/3 device testing
- [~] 12. Related/Player video rows: bidi segments scrambled; Arabic titles ellipsize on the wrong side (fixed with isolates + TextDirection.Content).
- [ ] 13. Pink/blue border around some thumbnails: no border code found in app; likely the thumbnail image itself (to verify with screenshot).
- [x] 4f. Raw IPTV username line removed.

## Status update (builds 1014-1017)
- Done in code, CI-verified only: items 1-9, Subscriptions avatars/RTL, R1 backup exclusion, fixed signing key + rising versionCode, in-app auto-update feed (NourTube2-apk), Videos tab quick actions + compact empty state, Arabic font + language-driven layout direction, bottom bar NOUR letters clipped, Subs spinner only on user pull, ISO upload dates formatted.
- Build 1017: IPTV cinema palette follows Light theme; one-time Nour TV welcome dialog.
- Not verified: R3 (saveBlocking deadlock), R4 (VPN). R2 (shared flavor IPTV account) left as is, owner decides.
- Open: item 12 thumbnail border (no border code found, needs an example).

## Status update (build 1028, from build-1027 device feedback)
- Live TV home flat channel grid removed. The IPTV lobby now opens on three equal partitions (Live / Movies / Series); each partition opens a category-divisions screen built from the portal's OWN categories (no invented groupings), each tile with a fitting outlined Material icon + readable count. Live division tiles open the list+preview layout; Movies/Series tiles open the poster grid with that category preselected.
- Live hero: the old "now showing" card showcased the catalog's first channel (the owner's portal leads with a junk "STATUS" channel). Now the hero is the last-played channel from history, hidden when there is none.
- Category icons: unified to the outlined Material set; new keyword rules for horror/action/drama/comedy/recently-added/languages so e.g. ENGLISH HORROR 2026, ENGLISH ACTION 2026 and أفلام اضيفت حديثا get fitting icons. Portal supplies NO category logos (Xtream categories are id+name only) — channel logos exist but category logos do not.
- Channel/movie poster images not loading (letter tiles everywhere): the app targets SDK 34 with no cleartext permission, so http:// image URLs from the portal were blocked while the https API worked. Enabled usesCleartextTraffic (IPTV streams/logos are commonly http). If a channel still shows a letter tile after this, the portal supplies no icon for it.
- IPTV lobby load time: the home no longer fetches the full live catalog on every cold start; each partition loads its section on demand (app-scoped cache after first load).
- VPN sheet stuck on "Fetching the server list...": the mirror api.vpngate.net is dead (TLS dies mid-handshake), removed; slow-trickle downloads of the 1.3 MB catalog could spin for minutes without tripping socket timeouts — added a 45s overall cap with chunked, cancellable reads so the sheet always ends in the list or a clear error + Retry.
- Home channel circles: subscriptions imported/seeded store a blank avatar (import formats carry no image), hence letters. Added a backfill: avatars from the shared feed's per-video channelAvatarUrl first, then up to 8 channel fetches per session for the rest; stored URL refreshed when the feed shows a new one. Coil disk-caches by URL.
- Not device-verified: logo loading after cleartext fix, divisions layout/RTL, VPN fetch timing on his network.

## Round 29 — Divisions icons/flags/families + capture (build 1029)

Fixed:
- Live divisions: unified line-style icons with more rules (VIP crown, crescent for Islamic, church for Christian, satellite for network bouquets like MBC/ART/Rotana/Nova, comedy/drama/action/horror/news/kids/music/docs, language tiles) — replaces the grey TV fallback for the groups the owner flagged (ART America, MBC, Nova, Kuwait, Italy, Germany, USA).
- Country groups show the country's flag emoji (~55 countries, English + Arabic + portal spellings like SAUDIA/YAMEN/LEBANAN; whole-word matching so OMAN doesn't hijack ROMANIA).
- Multi-quality portal categories (BEIN SPORT MINI 512K / LOW 1M / SD 2M / HQ 4M / PURE / H265 …) merge into ONE family tile that opens to its quality variants as cards; variants sorted low→high quality. Only categories sharing an exact base name merge — nothing invented.
- Zero-count categories hidden (the portal lists them but its own stream listing has no channels for them — tapping opened an empty grid).
- Live divisions: Favourites tile (only when favourites exist) opening the favourites bucket.
- The last chosen quality per family is remembered: tapping the family again opens that quality directly; the variant picker still appears when no choice is remembered (or the remembered one vanished from the portal).
- Screen recording from a player page (YouTube player and IPTV player) now captures ONLY the playing video instead of the whole screen incl. app UI: the capture is cropped to the video surface's on-screen bounds via a new OpenGL pipeline (VideoRegionRenderer), following the rect live so rotating to fullscreen mid-recording keeps the crop on the video. Outside a player page the recorder still mirrors the full screen.

Verified: unit tests (quality merge, icon/flag rules, crop UV math, encode sizes) + CI build. NOT device-tested: GL crop pipeline (vertical axis convention of the SurfaceTexture transform is the one assumption to check on device), flag emoji rendering on the owner's phone font, favourites tile navigation, remembered-quality flow, layout/RTL.

Known limits (recording crop): the crop rect is fixed per frame to the video surface; if the surface moves for a reason other than rotation (very rare), one frame may lag. If GL setup fails, recording falls back to the old full-screen mirror rather than failing. Screenshot (لقطة) already captured the video frame only (direct surface capture) — unchanged. IPTV player has no screenshot button (record only), as before.

Deferred: real channel-logo art on group tiles (portal API exposes no category logos; bundling broadcaster logos has trademark implications — reported, awaiting owner call).

## Round 30 — IPTV continue watching polish (owner request, build 1030)

Already shipped earlier (verified in code): movie tiles show a gold progress line when partly watched; a CONTINUE WATCHING row exists for movies and series; playback resumes from the saved position automatically; episode thumbnails already had progress bars.

Added:
- Series page: the last episode he watched (newest saved position in the visible season) pins to the TOP of the episode list with its progress bar; other episodes keep portal order below.
- Series page: episodes watched to the end (≥95% or natural playback end) get a gold watched check mark on the thumbnail. New finished-keys record in IptvPositionStore (previously a finished episode was indistinguishable from an untouched one); a partial re-watch clears the mark.
- Series page: the next episode to watch — the pinned partial one, else the first episode with no position and no finished mark — gets a gold ring on its thumbnail.

Verified: unit tests (position-store finished bookkeeping) + CI. NOT device-tested: pinning/ring/mark visuals, RTL layout, store persistence across app restarts.

## Round 30b — What's-new screen after updates (owner bug report)

Found: the app never had a per-update What's-new screen — only the first-run Welcome (flag welcome_shown_v3), in both this repo and the original it was copied from. Nothing was broken; the screen didn't exist.

Built: WhatsNewScreen shows once per new versionCode (PackageInfo-read, since this module doesn't generate BuildConfig), listing the build's changes from the whats_new_items string array (Arabic + English), dismissed with one button; the seen-version stamp lives in the shared settings prefs (last_seen_version_code_v1). Fresh installs keep seeing only the Welcome; both paths stamp the same key so they never stack. A build whose round leaves the array empty never shows the screen.

Maintenance note: each build that ships user-facing changes updates whats_new_items (values + values-ar) to that build's changes.

NOT device-tested: first-update appearance, Arabic layout.

## Round 31 (build after 1032): divisions logos, flags, counts
Owner feedback on build 1032: brand groups (OSN, ART, ROTANA, MBC, Al MAJD, beIN Movies) showed generic icons; Turkey/Netherlands/Arabic Mix had no flag; counts were cut off on tiles with two-line titles.
Built: real brand logos fetched at runtime from Eslamfoka/NourTube2-apk/logos (cached by Coil; icon fallback if the fetch fails); flags for TURKY/Nederland spellings and a globe for Arabic Mix; tile height 128 to 150 dp so the count is never clipped.
NOT device-tested: logo appearance on the real tile, network fetch on the phone, count clipping on his screen size.

## Round 32: recording start/stop stutter
Owner report on build 1032: a 1-2 s stutter in the player right after starting a recording and again around stopping.
Cause (code reading): ScreenRecordService did all its heavy work on the MAIN thread, and the service runs in the app process so the player froze with it: MediaStore insert, encoder + muxer + projection setup, the GL renderer handshake (up to a 5 s latch wait) on start; two thread joins (up to 2 s each), encoder stop/release, muxer finalize and the MediaStore update on stop.
Fix: all of it now runs on one dedicated worker thread (serialized, a stop can never overtake a start). Only startForeground and stopSelf stay on the main thread.
NOT device-tested. Residual risk: the encoder itself needs a moment to produce its first keyframes, so the first fraction of a second of the recorded file can still look uneven; that is not on the main thread.

## Round 33: series page feedback on 1032
1. Episode list pinned the last-watched episode on top (E02 above E01). Fixed: the list is always in natural order (sorted by episode number); watching only changes the row marks (progress bar / watched check / next-up ring).
2. The hero poster is now the resume button: tap plays the last-watched episode (its saved position resumes it), or the first episode if none watched. A small play badge sits on the poster.
3. Episode Download: replaced the red text button with the icon-style Download action used on the YouTube-style player page (outlined icon, same Full/Part chooser, same progress / done states).
NOT device-tested. Open question: item 3 is my reading of "the style approved on the YouTube-style page" (the outlined Download icon in its action row); needs his confirmation, a screenshot of the style he means would settle it.

## Round 34: more group pictures (Netflix, Marvel & DC, WWE, Tom & Jerry, Ramadan, theatre)
Owner ask: real pictures for the remaining big groups. Added runtime-fetched tiles (public feed repo logos/): netflix, marvel, dc, marvel-dc (combined), wwe, tom-jerry (all public-domain logos per Wikimedia Commons), ramadan (lantern photo, CC BY-SA 4.0 by Pshahma), theatre (comedy/tragedy masks, copyrighted free use). Matching is whole-word for Latin names and substring for Arabic (توم وجيري، رمضان، مسرح). Sources in NourTube2-apk/logos/CREDITS.md.
Verified: unit tests for the new mappings + CI. NOT device-tested: actual tile rendering and network fetch on his phone.
