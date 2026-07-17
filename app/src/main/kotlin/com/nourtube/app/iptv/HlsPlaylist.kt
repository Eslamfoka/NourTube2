package com.nourtube.app.iptv

/**
 * Pure HLS playlist parsing (backend-only for "download movie/series" -- see the plan/progress notes:
 * VOD/series here are served as HLS, not a plain file, so a real "download" needs to fetch the
 * playlist, pull every `.ts` media segment, and concatenate them into one file -- MPEG-TS segments are
 * a continuous packet stream designed to be joined by simple byte concatenation, no remuxing needed,
 * unlike fragmented-MP4 HLS. This file implements and tests the hard, correctness-critical part
 * (resolving which URLs to actually fetch, in order) but stops short of the fetch-loop/foreground
 * service/MediaStore-write/progress-UI pipeline around it: that's genuinely untestable end-to-end
 * without a device to run it on tonight, and a bug there (a hung service, a corrupt output file) is
 * actively harmful in a way "this parser returns the wrong URL" isn't -- so it deserves its own
 * dedicated, on-device-verified pass rather than being rushed in here.
 */

/**
 * True if [playlistText] is an HLS *master* playlist (lists variant sub-playlists by bandwidth via
 * `#EXT-X-STREAM-INF`) rather than a *media* playlist (lists segments directly via `#EXTINF`). A
 * portal's `/movie/.../id.mp4` redirect can land on either shape depending on the portal.
 */
fun isHlsMasterPlaylist(playlistText: String): Boolean = playlistText.contains("#EXT-X-STREAM-INF")

/**
 * Resolves the first variant sub-playlist URL from an HLS master playlist, or null if [playlistText]
 * isn't a master playlist at all (nothing further to resolve -- it's already a media playlist).
 * [playlistUrl] is the master playlist's own URL, needed to resolve a relative variant URI.
 *
 * Picks the *first* listed variant rather than the highest-bandwidth one -- a deliberate simplicity
 * choice for a capture tool that isn't adapting quality live and has no signal to judge "best" by
 * beyond the numbers in `BANDWIDTH=`, which aren't parsed here.
 */
fun resolveHlsVariantPlaylistUrl(playlistText: String, playlistUrl: String): String? {
    if (!isHlsMasterPlaylist(playlistText)) return null
    val lines = playlistText.lines().map { it.trim() }
    for (i in lines.indices) {
        if (!lines[i].startsWith("#EXT-X-STREAM-INF")) continue
        val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
        return resolveHlsUrl(playlistUrl, uri)
    }
    return null
}

/**
 * Resolves every segment URL, in order, from an HLS *media* playlist (tolerant of an empty or
 * non-HLS body, returning no segments rather than misparsing arbitrary text one line at a time --
 * same discipline as [parseM3uPlaylist]).
 */
fun parseHlsMediaPlaylistSegments(playlistText: String, playlistUrl: String): List<String> {
    if (!playlistText.contains("#EXTM3U") && !playlistText.contains("#EXTINF")) return emptyList()
    return playlistText.lines()
        .map { it.trim() }
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { resolveHlsUrl(playlistUrl, it) }
}

/** Resolves a (possibly relative, possibly root-relative) HLS URI against the playlist's own URL. */
private fun resolveHlsUrl(playlistUrl: String, uri: String): String =
    runCatching { java.net.URL(java.net.URL(playlistUrl), uri).toString() }.getOrDefault(uri)
