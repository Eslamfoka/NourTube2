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

    /**
     * A specific creator's recent videos. Round 13: served by the tikwm resolver's list API (the
     * only thing that actually worked on-device — TikTok's own pages are WAF-walled), with the old
     * page scrape kept as a last-ditch fallback.
     */
    suspend fun userVideos(handle: String): List<TikTokVideo> {
        val clean = handle.removePrefix("@").trim()
        return tikwmList("https://www.tikwm.com/api/user/posts?unique_id=$clean&count=30")
            .ifEmpty { fetchAndParse("https://www.tiktok.com/@$clean") }
    }

    /** Videos under a hashtag, via tikwm's challenge API (page-scrape fallback). */
    suspend fun hashtagVideos(tag: String): List<TikTokVideo> {
        val clean = tag.removePrefix("#").trim()
        return tikwmList(
            "https://www.tikwm.com/api/challenge/posts?challenge_name=${URLEncoder.encode(clean, "UTF-8")}&count=30",
        ).ifEmpty { fetchAndParse("https://www.tiktok.com/tag/$clean") }
    }

    /**
     * Keyword search, via tikwm's search API (Round 13 — this makes search REALLY work; the
     * previous TikTok-page scrape always hit the WAF and returned nothing).
     */
    suspend fun search(query: String): List<TikTokVideo> =
        tikwmList(
            "https://www.tikwm.com/api/feed/search?keywords=${URLEncoder.encode(query.trim(), "UTF-8")}&count=30",
        )

    /**
     * Trending via tikwm's feed API (Explore-page scrape fallback). Still NOT a personalized
     * For-You feed — that needs a logged-in account.
     */
    suspend fun trending(): List<TikTokVideo> =
        tikwmList("https://www.tikwm.com/api/feed/list?count=30")
            .ifEmpty { fetchAndParse("https://www.tiktok.com/explore") }

    private suspend fun tikwmList(api: String): List<TikTokVideo> = withContext(Dispatchers.IO) {
        get(api)?.let { parseResolverSearchResponse(it) } ?: emptyList()
    }

    /**
     * Round 13 UNIVERSAL resolver: any non-TikTok video page (Facebook, X, public sites…) via
     * its Open Graph tags. Instagram and other login-walled pages carry no og:video for anonymous
     * visitors — degrades to null and the UI says so honestly.
     */
    suspend fun resolveGenericUrl(url: String): TikTokVideo? = withContext(Dispatchers.IO) {
        val clean = Regex("""https?://\S+""").find(url)?.value ?: return@withContext null
        val html = get(clean) ?: return@withContext null
        parseOgVideo(html, clean)
    }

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
