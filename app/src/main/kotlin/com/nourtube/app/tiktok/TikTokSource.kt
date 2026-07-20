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
        // Round 21: tikwm's user/posts is Cloudflare-challenged now (HTTP 403 "Just a moment"), so
        // fall back to keyword search on the handle — the one tikwm endpoint that still answers.
        return tikwmList("/api/user/posts?unique_id=$clean&count=30").orKeywordSearch(clean)
    }

    /** Videos under a hashtag. Round 21: challenge/posts needs a challenge_id now, so fall back to search. */
    suspend fun hashtagVideos(tag: String): TikTokListResult {
        val clean = tag.removePrefix("#").trim()
        return tikwmList("/api/challenge/posts?challenge_name=${URLEncoder.encode(clean, "UTF-8")}&count=30")
            .orKeywordSearch(clean)
    }

    /**
     * Keyword search, via tikwm's search API — the one discovery endpoint that still answers
     * reliably (user/posts is Cloudflare-challenged, challenge/posts changed, feed/list region-gated),
     * so every other lookup falls back here.
     */
    suspend fun search(query: String): TikTokListResult =
        tikwmList("/api/feed/search?keywords=${URLEncoder.encode(query.trim(), "UTF-8")}&count=30")

    /**
     * Trending. tikwm's feed/list is region-gated ("region empty") from many networks, so fall back
     * to a generic keyword search so "For you" shows something rather than an empty wall. Still NOT a
     * personalized For-You feed — that needs a logged-in account.
     */
    suspend fun trending(): TikTokListResult {
        val feed = tikwmList("/api/feed/list?count=30")
        return if (feed.videos.isNotEmpty()) feed else search("fyp")
    }

    /**
     * Round 21: the shared fallback to keyword [search] for the @user/#hashtag endpoints that tikwm
     * no longer serves. Keeps the original result if it already has videos (or [term] is blank).
     */
    private suspend fun TikTokListResult.orKeywordSearch(term: String): TikTokListResult =
        if (videos.isNotEmpty() || term.isBlank()) this else search(term)

    /**
     * Runs a tikwm list [path] (e.g. "/api/feed/search?...") against each mirror host in turn
     * (Round 20): if the primary host is blocked/down on the user's network, the mirror may still
     * answer. Returns as soon as a host yields videos; a genuine empty (code:0) short-circuits;
     * otherwise keeps the most useful failure reason for the UI.
     */
    private suspend fun tikwmList(path: String): TikTokListResult = withContext(Dispatchers.IO) {
        var lastFailure: String? = null
        for (host in TIKWM_HOSTS) {
            var attempt = 0
            while (attempt < TIKWM_ATTEMPTS) {
                attempt++
                val response = pacedGet(host + path)
                val body = response.body
                if (body == null) {
                    lastFailure = response.error ?: "network error"
                    break // this host is unreachable — fail over to the next mirror
                }
                val videos = parseResolverSearchResponse(body)
                if (videos.isNotEmpty()) return@withContext TikTokListResult(videos)
                val failure = parseResolverFailureMessage(body)
                    ?: return@withContext TikTokListResult(emptyList()) // code:0 = genuinely no results
                lastFailure = failure
                if (isResolverRateLimit(failure) && attempt < TIKWM_ATTEMPTS) {
                    delay(TIKWM_RATE_LIMIT_BACKOFF_MS) // wait out the 1 req/s window, retry same host
                } else {
                    break // not a rate limit (e.g. region-empty) — fail over to the next mirror
                }
            }
        }
        TikTokListResult(emptyList(), lastFailure)
    }

    /**
     * Round 13/20 UNIVERSAL resolver: any non-TikTok video page via its embedded media. Facebook
     * (Round 20) is handled specially — it embeds the mp4 in its page JSON (browser_native_*_url),
     * so we fetch the MOBILE host with a mobile UA (serves more to logged-out visitors) and pull
     * that out, then fall back to Open Graph tags. Login-walled pages (private videos, most
     * `/share/v/` links, Instagram) expose nothing anonymously — those degrade to null and the UI
     * says so honestly.
     */
    suspend fun resolveGenericUrl(url: String): TikTokVideo? = withContext(Dispatchers.IO) {
        val clean = Regex("""https?://\S+""").find(url)?.value ?: return@withContext null
        if (clean.contains("facebook.com") || clean.contains("fb.watch")) {
            val mobileUrl = clean
                .replace("://www.facebook.com", "://m.facebook.com")
                .replace("://facebook.com", "://m.facebook.com")
            val html = get(mobileUrl, MOBILE_UA).body ?: get(clean, MOBILE_UA).body
            if (html != null) {
                parseFacebookVideoUrl(html)?.let { fb ->
                    return@withContext TikTokVideo(
                        id = "fb-" + clean.hashCode().toUInt().toString(16),
                        description = "Facebook video",
                        author = "Facebook",
                        playUrl = fb,
                        coverUrl = null,
                        sourceUrl = clean,
                    )
                }
                parseOgVideo(html, clean)?.let { return@withContext it }
            }
            return@withContext null
        }
        val html = get(clean).body ?: return@withContext null
        parseOgVideo(html, clean)
    }

    /**
     * Resolves a single pasted/shared TikTok video URL to its no-watermark playable video (Round
     * 11). This is the RELIABLE path — TikTok's own site blocks anonymous scraping (WAF), but a
     * public resolver takes a video link and returns the clean mp4. Round 20: tries each mirror
     * host. Best-effort — degrades to null if every resolver is down/rate-limited.
     */
    suspend fun resolveUrl(url: String): TikTokVideo? = withContext(Dispatchers.IO) {
        // Share sheets paste text AROUND the link ("Check this! https://vt.tiktok.com/xyz/ #fun") —
        // extract the URL itself rather than sending the whole blob to the resolver.
        val clean = Regex("""https?://\S*tiktok\.com\S*""").find(url)?.value ?: return@withContext null
        val encoded = URLEncoder.encode(clean, "UTF-8")
        for (host in TIKWM_HOSTS) {
            // hd=1 asks for the no-watermark HD rendition; the plain retry covers videos where the
            // HD variant is missing or the param is rejected.
            val resolved = listOf("$host/api/?url=$encoded&hd=1", "$host/api/?url=$encoded")
                .firstNotNullOfOrNull { api -> pacedGet(api).body?.let { parseResolverResponse(it) } }
            if (resolved != null) return@withContext resolved
        }
        null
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

    private fun get(url: String, userAgent: String = DESKTOP_UA): HttpResult {
        val connection = runCatching { java.net.URL(url).openConnection() as HttpURLConnection }
            .getOrElse { return HttpResult(null, it.simpleReason()) }
        connection.apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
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
        // Round 20: mirror hosts — if one is blocked on the user's network the other may answer.
        val TIKWM_HOSTS = listOf("https://www.tikwm.com", "https://tikwm.com")
        const val TIKWM_MIN_INTERVAL_MS = 1_100L
        const val TIKWM_RATE_LIMIT_BACKOFF_MS = 1_300L
        const val TIKWM_ATTEMPTS = 3

        /** A real desktop browser UA gets the server-rendered page that embeds the video JSON. */
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Safari/537.36"

        /** A mobile UA gets Facebook's m.facebook.com HTML, which embeds public videos' mp4 URLs. */
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
