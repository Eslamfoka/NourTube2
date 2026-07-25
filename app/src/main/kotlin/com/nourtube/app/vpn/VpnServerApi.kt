package com.nourtube.app.vpn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches the VPN server catalog.
 *
 * **Why this changed:** the original endpoint (`site43.mobilejumps.org`) was the reference app's
 * private backend — third-party infrastructure NourTube doesn't control. It stopped answering, so
 * `fetchServers()` always returned an empty list, the picker was always empty, and the VPN could
 * never connect to anything. The only working path was importing your own `.ovpn` by hand.
 *
 * The replacement is **VPN Gate** (`vpngate.net`), the University of Tsukuba's public academic
 * relay experiment: an anonymous, no-account CSV catalog where every row carries a complete,
 * ready-to-use `.ovpn` config. Those configs are what [IcsOpenVpnEngine] needs, so servers picked
 * from this list actually establish a tunnel.
 *
 * Two mirrors are tried in order, because the primary host is occasionally rate-limited. Parsing is
 * the pure, unit-tested [parseVpnGateCsv]; failures come back as a [VpnServerResult] carrying a
 * human-readable reason instead of a bare empty list, so the sheet can say what went wrong.
 */
@Singleton
class VpnServerApi @Inject constructor() {

    private var cached: List<VpnCountry> = emptyList()
    private var cachedAtMs: Long = 0L

    /**
     * The server catalog, from a ~15-minute in-memory cache when possible.
     *
     * The catalog is a **1.3 MB CSV** carrying a full base64 `.ovpn` per row, so a cold fetch takes
     * real seconds on mobile data — and 0.20.0 re-fetched it every single time the VPN sheet opened,
     * which is why opening it felt so slow. The list barely changes minute to minute, so after the
     * first fetch, reopening the sheet is instant. [forceRefresh] backs the sheet's Retry button.
     */
    suspend fun fetchServers(forceRefresh: Boolean = false): VpnServerResult = withContext(Dispatchers.IO) {
        val age = System.currentTimeMillis() - cachedAtMs
        if (!forceRefresh && cached.isNotEmpty() && age < CACHE_TTL_MS) {
            return@withContext VpnServerResult(cached)
        }
        var lastError: String? = null
        for (endpoint in ENDPOINTS) {
            when (val outcome = fetchFrom(endpoint)) {
                is Outcome.Ok -> {
                    val countries = parseVpnGateCsv(outcome.body)
                    if (countries.isNotEmpty()) {
                        cached = countries
                        cachedAtMs = System.currentTimeMillis()
                        return@withContext VpnServerResult(countries)
                    }
                    lastError = "The server list came back empty. Try again in a minute."
                }
                is Outcome.Err -> lastError = outcome.reason
            }
        }
        // A stale list beats no list: the servers in it are probably still up, and the alternative
        // is an empty picker.
        if (cached.isNotEmpty()) return@withContext VpnServerResult(cached)
        VpnServerResult(emptyList(), lastError ?: "Couldn't reach the server list.")
    }

    private fun fetchFrom(endpoint: String): Outcome {
        val connection = runCatching {
            (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                // Tightened from 15s/25s: with two mirrors tried in sequence, the old values meant
                // a dead primary could leave the sheet spinning for 40 seconds before the second
                // one was even attempted.
                connectTimeout = 8_000
                readTimeout = 15_000
                // The catalog is ~1.3 MB of text and gzips to a fraction of that.
                setRequestProperty("Accept-Encoding", "gzip")
                instanceFollowRedirects = true
                setRequestProperty("Accept", "text/plain, */*")
                // VPN Gate rejects requests with no User-Agent.
                setRequestProperty("User-Agent", "NourTube/1.0 (Android)")
            }
        }.getOrNull() ?: return Outcome.Err("Couldn't open a connection to the server list.")

        return try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                Outcome.Err("The server list returned HTTP $code.")
            } else {
                // HttpURLConnection only gunzips transparently when it set Accept-Encoding itself;
                // because we asked for gzip explicitly above, unwrapping is now our job.
                val raw = connection.inputStream
                val stream = if (connection.contentEncoding.equals("gzip", ignoreCase = true)) {
                    java.util.zip.GZIPInputStream(raw)
                } else {
                    raw
                }
                Outcome.Ok(stream.bufferedReader().use { it.readText() })
            }
        } catch (e: Exception) {
            Outcome.Err(e.message?.takeIf { it.isNotBlank() } ?: "No connection.")
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private sealed interface Outcome {
        data class Ok(val body: String) : Outcome
        data class Err(val reason: String) : Outcome
    }

    companion object {
        /** How long a fetched catalog stays good. The volunteer list barely moves minute to minute. */
        private const val CACHE_TTL_MS = 15 * 60 * 1000L

        /** VPN Gate's catalog, primary then mirror. Both serve the same CSV shape. */
        val ENDPOINTS = listOf(
            "https://www.vpngate.net/api/iphone/",
            "https://api.vpngate.net/api/iphone/",
        )
    }
}
