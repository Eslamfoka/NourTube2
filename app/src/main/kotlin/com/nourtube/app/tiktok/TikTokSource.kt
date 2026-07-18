package com.nourtube.app.tiktok

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches TikTok videos by scraping the embedded JSON from TikTok's public web pages (Round 10).
 *
 * HONEST CAVEATS (documented, not hidden): TikTok has no public API and actively fights scrapers
 * with signed requests + frequent HTML/JSON changes. This uses a desktop User-Agent to get the
 * server-rendered page that still embeds video data. It works for a specific USER (@handle),
 * HASHTAG, SEARCH, and a single video URL. A true personalized "For You" feed is impossible without
 * a logged-in account, so [trending] falls back to the Explore page and may be empty/limited. When
 * TikTok changes its markup this WILL break and need a parser update — unlike the stable
 * NewPipe/YouTube path. Every call degrades to an empty list rather than throwing.
 */
@Singleton
class TikTokSource @Inject constructor() {

    /** A specific creator's recent videos: `tiktok.com/@handle`. */
    suspend fun userVideos(handle: String): List<TikTokVideo> =
        fetchAndParse("https://www.tiktok.com/@${handle.removePrefix("@").trim()}")

    /** Videos under a hashtag: `tiktok.com/tag/name`. */
    suspend fun hashtagVideos(tag: String): List<TikTokVideo> =
        fetchAndParse("https://www.tiktok.com/tag/${tag.removePrefix("#").trim()}")

    /** Search results (best-effort; TikTok gates search heavily). */
    suspend fun search(query: String): List<TikTokVideo> =
        fetchAndParse("https://www.tiktok.com/search?q=${URLEncoder.encode(query.trim(), "UTF-8")}")

    /**
     * Best-effort "trending": the Explore page. NOT a personalized For-You feed (impossible without
     * login) — the caller re-ranks by local activity and labels it honestly.
     */
    suspend fun trending(): List<TikTokVideo> = fetchAndParse("https://www.tiktok.com/explore")

    /**
     * Resolves a single pasted/shared TikTok video URL to its no-watermark playable video (Round
     * 11). This is the RELIABLE path — TikTok's own site blocks anonymous scraping (WAF), but a
     * public resolver takes a video link and returns the clean mp4. Third-party + best-effort:
     * degrades to null if the resolver is down/rate-limited.
     */
    suspend fun resolveUrl(url: String): TikTokVideo? = withContext(Dispatchers.IO) {
        // Share sheets paste text AROUND the link ("Check this! https://vt.tiktok.com/xyz/ #fun") —
        // extract the URL itself rather than sending the whole blob to the resolver.
        val clean = Regex("""https?://\S*tiktok\.com\S*""").find(url)?.value ?: return@withContext null
        // hd=1 asks for the no-watermark HD rendition (and absolute URLs); plain retry without it
        // covers videos where the HD variant is missing or the param is rejected.
        listOf(
            "https://www.tikwm.com/api/?url=${URLEncoder.encode(clean, "UTF-8")}&hd=1",
            "https://www.tikwm.com/api/?url=${URLEncoder.encode(clean, "UTF-8")}",
        ).firstNotNullOfOrNull { api -> get(api)?.let { parseResolverResponse(it) } }
    }

    private suspend fun fetchAndParse(url: String): List<TikTokVideo> = withContext(Dispatchers.IO) {
        val html = get(url) ?: return@withContext emptyList()
        parseTikTokPage(html)
    }

    private fun get(url: String): String? {
        val connection = runCatching { java.net.URL(url).openConnection() as HttpURLConnection }.getOrNull()
            ?: return null
        connection.apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            // A real desktop browser UA gets the server-rendered page that embeds the video JSON.
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Chrome/120.0.0.0 Safari/537.36",
            )
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
