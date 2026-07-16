package com.nourtube.app.vpn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches the VPN server list from the reference operator's API (B6) and parses it with the pure
 * [parseVpnServers]. Uses plain [HttpURLConnection] on [Dispatchers.IO] -- no extra HTTP dependency.
 *
 * NOTE: `site43.mobilejumps.org` is third-party infrastructure NourTube doesn't control; it can
 * rate-limit, change shape, or disappear. Failures degrade to an empty list (surfaced by the caller
 * as "couldn't load servers") rather than throwing.
 */
@Singleton
class VpnServerApi @Inject constructor() {

    suspend fun fetchServers(): List<VpnCountry> = withContext(Dispatchers.IO) {
        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext emptyList()
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parseVpnServers(body)
        } catch (e: Exception) {
            emptyList()
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val ENDPOINT = "https://site43.mobilejumps.org/api/"
    }
}
