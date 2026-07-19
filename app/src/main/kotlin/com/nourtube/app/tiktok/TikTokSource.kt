package com.nourtube.app.tiktok

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A list fetch outcome that keeps the failure reason instead of collapsing everything into an
 * empty list (Round 14). [failure] is null on success — so an empty [videos] with a null
 * [failure] is a genuine "no results", while a non-null [failure] tells the UI (and the user)
 * exactly what went wrong (rate limit, network block, resolver error).
 */
data class TikTokListResult(
    val videos: List<TikTokVideo>,
    val failure: String? = null,
)

/**
 * Fetches TikTok videos by scraping the embedded JSON from TikTok's public web pages (Round 10).
 *
 * HONEST CAVEATS (documented, not hidden): TikTok has no public API and actively fights scrapers
 * with signed requests + frequent HTML/JSON changes. This uses a desktop User-Agent to get the
 * server-rendered page that still embeds video data. It works for a specific USER (@handle),
 * HASHTAG, SEARCH, and a single video URL. A true personalized "For You" feed is impossible without
 * a logged-in account, so [trending] falls back to the Explore page and may be empty/limited. When
 * TikTok changes its markup this WILL break and need a parser update — unlike the stable
 * NewPipe/YouTube path.
 *
 * Round 14: tikwm's free tier allows ONE request per second per IP and answers faster calls with
 * `{"code":-1,"msg":"Free Api Limit..."}` — which previous rounds silently rendered as an empty
 * feed (the on-device "search not working"). All tikwm calls now go through [pacedGet]: a mutex
 * serializes them ≥[TIKWM_MIN_INTERVAL_MS] apart, rate-limit answers are retried after a pause,
 * and failures carry their reason up to the UI instead of dissolving into emptiness.
 */
@Singleton
class TikTokSource @Inject constructor() {

    /**
     * A specific creator's recent videos. Round 13: served by the tikwm resolver's list API (the
     * only thing that actually worked on-device — TikTok's own pages are WAF-walled), with the old
     * page scrape kept as a last-ditch fallback.
     */
    suspend fun userVideos(handle: String): TikTokListResult {
        val clean = handle.removePrefix("@").trim()
        return tikwmList("https://www.tikwm.com/api/user/posts?unique_id=$clean&count=30")
            .withPageScrapeFallback("https://www.tiktok.com/@$clean")
    }

    /** Videos under a hashtag, via tikwm's challenge API (page-scrape fallback). */
    suspend fun hashtagVideos(tag: String): TikTokListResult {
        val clean = tag.removePrefix("#").trim()
        return tikwmList(
            "https://www.tikwm.com/api/challenge/posts?challenge_name=${URLEncoder.encode(clean, "UTF-8")}&count=30",
        ).withPageScrapeFallback("https://www.tiktok.com/tag/$clean")
    }

    /**
     * Keyword search, via tikwm's search API (Round 13 — this makes search REALLY work; the
     * previous TikTok-page scrape always hit the WAF and returned nothing).
     */
    suspend fun search(query: String): TikTokListResult =
        tikwmList(
            "https://www.tikwm.com/api/feed/search?keywords=${URLEncoder.encode(query.trim(), "UTF-8")}&count=30",
        )

    /**
     * Trending via tikwm's feed API (Explore-page scrape fallback). Still NOT a personalized
     * For-You feed — that needs a logged-in account.
     */
    suspend fun trending(): TikTokListResult =
        tikwmList("https://www.tikwm.com/api/feed/list?count=30")
            .withPageScrapeFallback("https://www.tiktok.com/explore")

    /** tikwm failed → try the old TikTok page scrape; keep tikwm's failure reason if both miss. */
    private suspend fun TikTokListResult.withPageScrapeFallback(pageUrl: String): TikTokListResult {
        if (videos.isNotEmpty()) return this
        val scraped = fetchAndParse(pageUrl)
        return if (scraped.isNotEmpty()) TikTokListResult(scraped) else this
    }

    private suspend fun tikwmList(api: String): TikTokListResult = withContext(Dispatchers.IO) {
        var lastFailure: String? = null
        repeat(TIKWM_ATTEMPTS) { attempt ->
            val response = pacedGet(api)
            val body = response.body
            if (body == null) {
                // Network-level failure (DNS/SSL/timeout/HTTP error) — retrying rarely helps.
                return@withContext TikTokListResult(emptyList(), response.error ?: "network error")
            }
            val videos = parseResolverSearchResponse(body)
            if (videos.isNotEmpty()) return@withContext TikTokListResult(videos)
            val failure = parseResolverFailureMessage(body)
                ?: return@withContext TikTokListResult(emptyList()) // code:0, genuinely no results
            lastFailure = failure
            // Rate-limited: wait out the window and try again (pacedGet adds its own spacing).
            if (!isResolverRateLimit(failure) || attempt == TIKWM_ATTEMPTS - 1) {
                return@withContext TikTokListResult(emptyList(), failure)
            }
            delay(TIKWM_RATE_LIMIT_BACKOFF_MS)
        }
        TikTokListResult(emptyList(), lastFailure)
    }

    /**
     * Round 13 UNIVERSAL resolver: any non-TikTok video page (Facebook, X, public sites…) via
     * its Open Graph tags. Instagram and other login-walled pages carry no og:video for anonymous
     * visitors — degrades to null and the UI says so honestly.
     */
    suspend fun resolveGenericUrl(url: String): TikTokVideo? = withContext(Dispatchers.IO) {
        val clean = Regex("""https?://\S+""").find(url)?.value ?: return@withContext null
        val html = get(clean).body ?: return@withContext null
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
        ).firstNotNullOfOrNull { api -> pacedGet(api).body?.let { parseResolverResponse(it) } }
    }

    private suspend fun fetchAndParse(url: String): List<TikTokVideo> = withContext(Dispatchers.IO) {
        val html = get(url).body ?: return@withContext emptyList()
        parseTikTokPage(html)
    }

    // ---- transport -----------------------------------------------------------------------------

    /** An HTTP response body, or the human-readable reason there isn't one. */
    private data class HttpResult(val body: String?, val error: String? = null)

    private val tikwmMutex = Mutex()
    private var lastTikwmRequestAt = 0L

    /**
     * Serializes tikwm calls and keeps them ≥[TIKWM_MIN_INTERVAL_MS] apart — the free tier allows
     * 1 request/second, and back-to-back calls (trending + search, hd + plain retry) were getting
     * rate-limited into silent emptiness.
     */
    private suspend fun pacedGet(url: String): HttpResult = tikwmMutex.withLock {
        val sinceLast = System.currentTimeMillis() - lastTikwmRequestAt
        if (sinceLast in 0 until TIKWM_MIN_INTERVAL_MS) delay(TIKWM_MIN_INTERVAL_MS - sinceLast)
        val result = get(url)
        lastTikwmRequestAt = System.currentTimeMillis()
        result
    }

    private fun get(url: String): HttpResult {
        val connection = runCatching { java.net.URL(url).openConnection() as HttpURLConnection }
            .getOrElse { return HttpResult(null, it.simpleReason()) }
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
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) return HttpResult(null, "HTTP $code")
            HttpResult(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            HttpResult(null, e.simpleReason())
        } finally {
            connection.disconnect()
        }
    }

    /** "UnknownHostException: www.tikwm.com" beats a bare null for diagnosing a blocked network. */
    private fun Throwable.simpleReason(): String =
        javaClass.simpleName + (message?.let { ": $it" } ?: "")

    private companion object {
        const val TIKWM_MIN_INTERVAL_MS = 1_100L
        const val TIKWM_RATE_LIMIT_BACKOFF_MS = 1_300L
        const val TIKWM_ATTEMPTS = 3
    }
}
