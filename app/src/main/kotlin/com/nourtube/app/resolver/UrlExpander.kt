package com.nourtube.app.resolver

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Follows a short link to the page it points at (v1.11.9).
 *
 * Needed because cobalt refuses short links outright -- `fb.watch/…` answers
 * `error.api.fetch.short_link` -- while resolving the canonical URL it redirects to works. Probed
 * live 2026-08-13: `fb.watch/<id>/` → `302` → `https://www.facebook.com/…`.
 *
 * Anonymous, plain `GET` with a mobile User-Agent, no cookies, no credentials, and nothing stored.
 * It reads only the redirect chain a browser would follow for the same link, so it obtains no
 * access the person who shared the link did not already have.
 */
@Singleton
open class UrlExpander @Inject constructor() {

    /**
     * Returns the URL [url] finally redirects to, or [url] itself if it does not redirect or
     * anything goes wrong.
     *
     * **Never throws and never returns null**: expansion is an optimisation on the way to a
     * resolver, so a failure here must degrade to "resolve the original URL", not to an error the
     * user sees. Redirects are followed manually rather than via `instanceFollowRedirects` because
     * `HttpURLConnection` silently stops at a cross-protocol hop (https → http), which is exactly
     * where a shortener chain tends to change scheme.
     */
    open suspend fun expand(url: String, maxHops: Int = MAX_HOPS): String = withContext(Dispatchers.IO) {
        var current = url
        repeat(maxHops) {
            val next = singleHop(current) ?: return@withContext current
            if (next == current) return@withContext current
            current = next
        }
        current
    }

    /** One redirect hop: the `Location` of a 3xx, resolved against [url], or null when not a redirect. */
    private fun singleHop(url: String): String? {
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", MOBILE_UA)
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
            val code = connection.responseCode
            if (code !in 300..399) return null
            val location = connection.getHeaderField("Location") ?: return null
            runCatching { URL(URL(url), location).toString() }.getOrNull()
        } catch (e: Exception) {
            null
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private companion object {
        /** Enough for a shortener chain, short enough that a redirect loop cannot hang a resolve. */
        const val MAX_HOPS = 5

        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
