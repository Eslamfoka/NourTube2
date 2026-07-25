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

    suspend fun fetchServers(): VpnServerResult = withContext(Dispatchers.IO) {
        var lastError: String? = null
        for (endpoint in ENDPOINTS) {
            when (val outcome = fetchFrom(endpoint)) {
                is Outcome.Ok -> {
                    val countries = parseVpnGateCsv(outcome.body)
                    if (countries.isNotEmpty()) return@withContext VpnServerResult(countries)
                    lastError = "The server list came back empty. Try again in a minute."
                }
                is Outcome.Err -> lastError = outcome.reason
            }
        }
        VpnServerResult(emptyList(), lastError ?: "Couldn't reach the server list.")
    }

    private fun fetchFrom(endpoint: String): Outcome {
        val connection = runCatching {
            (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 25_000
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
                Outcome.Ok(connection.inputStream.bufferedReader().use { it.readText() })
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
        /** VPN Gate's catalog, primary then mirror. Both serve the same CSV shape. */
        val ENDPOINTS = listOf(
            "https://www.vpngate.net/api/iphone/",
            "https://api.vpngate.net/api/iphone/",
        )
    }
}
