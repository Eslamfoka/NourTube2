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
