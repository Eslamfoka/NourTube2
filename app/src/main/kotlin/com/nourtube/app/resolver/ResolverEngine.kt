package com.nourtube.app.resolver

import com.nourtube.app.tiktok.TikTokSource
import com.nourtube.app.tiktok.TikTokVideo
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The paste/share "resolver engine": turns any public video link into a playable [TikTokVideo]
 * (its `playUrl` is a direct stream the app already plays + downloads via the TikTok feed player
 * and the direct-download path).
 *
 * Resolution order is per-site, tuned for reliability and to match what the Telegram bots do:
 *  - **TikTok** → tikwm (no-watermark) first, cobalt fallback.
 *  - **Direct media** (`.mp4`/`.m3u8`/…) → play as-is, no resolver call.
 *  - **Facebook / Instagram / X / everything else** → cobalt (the server-side engine) first, then the
 *    page's own Open-Graph / Facebook-JSON scrape as a last-ditch fallback.
 *
 * Facebook Reels — the owner's #1 case — go through cobalt, which extracts the public CDN MP4 the
 * old anonymous HTML scrape can no longer reach.
 */
@Singleton
class ResolverEngine @Inject constructor(
    private val tikTokSource: TikTokSource,
    private val cobalt: CobaltResolver,
) {
    /** Extracts the URL from [rawShareOrPasteText] (share sheets add surrounding text) and resolves it. */
    suspend fun resolve(rawShareOrPasteText: String): TikTokVideo? {
        val url = URL_IN_TEXT.find(rawShareOrPasteText)?.value ?: return null
        val lower = url.lowercase()
        return when {
            lower.contains("tiktok.com") -> tikTokSource.resolveUrl(url) ?: cobalt.resolve(url)
            isDirectMediaUrl(lower) -> directMediaVideo(url)
            else -> cobalt.resolve(url) ?: tikTokSource.resolveGenericUrl(url)
        }
    }

    private fun directMediaVideo(url: String) = TikTokVideo(
        id = "direct-" + url.hashCode().toUInt().toString(16),
        description = "Video",
        author = "",
        playUrl = url,
        coverUrl = null,
        sourceUrl = url,
    )

    companion object {
        private val URL_IN_TEXT = Regex("""https?://\S+""")
        private val DIRECT_MEDIA_EXTS = listOf(".mp4", ".m3u8", ".webm", ".mkv", ".mov", ".m4v")

        /** Whether [lowerUrl] points straight at a media file (checked on the path, before the query). */
        fun isDirectMediaUrl(lowerUrl: String): Boolean {
            val path = lowerUrl.substringBefore('?')
            return DIRECT_MEDIA_EXTS.any { path.endsWith(it) }
        }
    }
}
