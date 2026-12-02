# NourTube2 - UI/UX and risk issues (from review of Eslamfoka/nourtube, Dec 2 2026)

Status key: [ ] open, [~] in progress, [x] done

Priority: IPTV credential issues first, then items 1 and 2, then Settings/Services consistency.

## Security / risk
- [x] R1. "Backup my data" writes the IPTV login in a plain file in Downloads.
- [ ] R2. IPTV login is embedded in the shared build.
- [ ] R3. Deadlock flagged earlier.
- [ ] R4. Unobserved VPN flagged earlier.

## UI/UX
- [~] 1. Subscriptions: loading spinner overlaps the Kids Mode text; text truncated.
- [x] 2. Home: view count bidi bug ("Elhistery _ 48 - K views", should read 48K); mixed RTL/LTR in one line.
- [~] 3. Library: Recent item shows raw id "ext_11b2d0979b6f", 00:00, no thumbnail.
- [x] 4a. Live TV: greeting shows the raw IPTV username as the name.
- [x] 4b. Live TV: "What do you want to watch tonight" shown at 1pm (time-aware text).
- [~] 4c. "Last updated: never" on Live/Movies/Series.
- [x] 4d. Expiration line cut off by the bottom bar.
- [x] 4e. "LIVE WITH" label truncated.
- [ ] 5. Videos tab: mostly empty space; header icons without labels; duplicate search (icon plus bar).
- [ ] 6. Bottom bar: 7 tabs crowded, "Services" touches the edge, red N behind icons unclear.
- [ ] 7. English UI with Arabic content; no Arabic-tuned font; only 3 text styles.
- [~] 8. Browser Top Sites: first tile has no icon.
- [~] 9a. Services cards grey-violet, not brand red/gold.
- [~] 9b. Settings: plain red text rows, no icons/dividers/grouping; oversized Theme radio spacing.
- [~] 9c. Report a problem / Share by QR / Share NourTube / Check for updates duplicated in Services and Settings.
- [ ] 11a. Cinema sections ignore Light theme (two looks).
- [ ] 11b. Language switch keeps old RTL/LTR until restart.
- [ ] 11c. Nour TV still on Welcome screen.

## Added from build-2/3 device testing
- [~] 12. Related/Player video rows: bidi segments scrambled; Arabic titles ellipsize on the wrong side (fixed with isolates + TextDirection.Content).
- [ ] 13. Pink/blue border around some thumbnails: no border code found in app; likely the thumbnail image itself (to verify with screenshot).
- [x] 4f. Raw IPTV username line removed.
