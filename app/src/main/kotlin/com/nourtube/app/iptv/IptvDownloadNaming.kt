package com.nourtube.app.iptv

/** Characters invalid (or awkward) in a filename across common filesystems -- mirrors DownloadRouting's list. */
private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\r\\n\\t]")

/** Mirrors `ScreenshotSaver`/`ClipTrimming`/`downloadFileName`'s cap so a pathological title can't blow filesystem limits. */
private const val MAX_SANITIZED_TITLE_LENGTH = 200

/**
 * Builds the display filename for a downloaded IPTV movie/episode. The output is a `.ts` file
 * because [IptvDownloadWorker] concatenates raw MPEG-TS segments byte-for-byte (see
 * [HlsPlaylist]'s KDoc) rather than remuxing into an `.mp4` container -- `.ts` is the honest
 * extension for what's actually on disk, and VLC/most modern players open it directly.
 *
 * Extracted as a pure function -- mirrors the established `downloadFileName`/`screenRecordingFileName`
 * pattern elsewhere in this codebase -- so sanitization stays unit-testable without touching
 * MediaStore.
 */
fun iptvDownloadFileName(title: String, timestampMillis: Long): String {
    val safeTitle = title
        .trim()
        .replace(INVALID_FILENAME_CHARS, "_")
        .ifBlank { "NourTube Download" }
        .take(MAX_SANITIZED_TITLE_LENGTH)
    return "${safeTitle}_$timestampMillis.ts"
}
