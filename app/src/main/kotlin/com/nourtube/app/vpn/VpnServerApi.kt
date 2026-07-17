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
            instanceFollowRedirects = true // the endpoint 301-redirects to /public/api
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Dart/3.2 (dart:io)")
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
