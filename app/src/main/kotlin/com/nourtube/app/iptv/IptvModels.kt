package com.nourtube.app.iptv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * IPTV data models + pure Xtream Codes helpers (Part D). Everything here is dependency-free (no
 * network, no Android) and unit-tested, matching the codebase's parser discipline
 * ([com.nourtube.app.vpn.parseVpnServers], `TakeoutSubscriptionsParser`, etc.).
 *
 * Xtream Codes is the near-universal username+password IPTV portal API: a `player_api.php` endpoint
 * for auth + category/stream listings, and predictable `/live|movie/{user}/{pass}/{id}.{ext}` stream
 * URLs. This is what "log in with a server URL + username + password" almost always means.
 */

/** The user's IPTV portal credentials (Xtream Codes). [serverUrl] is normalized via [normalizeIptvServerUrl]. */
data class IptvCredentials(
    val serverUrl: String,
    val username: String,
    val password: String,
)

/** A channel category/group (Xtream `get_live_categories`). */
data class IptvCategory(val id: String, val name: String)

/** A single live channel (Xtream `get_live_streams`). */
data class IptvChannel(
    val streamId: String,
    val name: String,
    val iconUrl: String?,
    val categoryId: String?,
)

private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

private fun JsonElement?.str(): String = when (this) {
    is JsonPrimitive -> contentOrNull ?: ""
    else -> ""
}

private fun String.parseJsonArrayOrNull(): JsonArray? =
    runCatching { lenientJson.parseToJsonElement(this) as? JsonArray }.getOrNull()

private fun String.parseJsonObjectOrNull(): JsonObject? =
    runCatching { lenientJson.parseToJsonElement(this) as? JsonObject }.getOrNull()

/**
 * Whether an Xtream `player_api.php` login response indicates a valid, active account: `user_info`
 * present with `auth == 1` and a non-"Disabled"/"Banned"/"Expired" status. Any parse failure or a
 * missing/zero `auth` is treated as a failed login.
 */
fun parseXtreamAuthSuccess(json: String): Boolean {
    val root = json.parseJsonObjectOrNull() ?: return false
    val userInfo = root["user_info"] as? JsonObject ?: return false
    val auth = userInfo["auth"].str()
    if (auth != "1") return false
    val status = userInfo["status"].str().lowercase()
    return status.isEmpty() || status == "active"
}

/** Parses an Xtream `get_live_categories` / `get_vod_categories` response into [IptvCategory]s. */
fun parseXtreamCategories(json: String): List<IptvCategory> {
    val array = json.parseJsonArrayOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj["category_id"].str()
        val name = obj["category_name"].str()
        if (id.isBlank() || name.isBlank()) null else IptvCategory(id, name)
    }
}

/** Parses an Xtream `get_live_streams` response into [IptvChannel]s (drops entries with no stream id). */
fun parseXtreamLiveStreams(json: String): List<IptvChannel> {
    val array = json.parseJsonArrayOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val streamId = obj["stream_id"].str()
        if (streamId.isBlank()) return@mapNotNull null
        IptvChannel(
            streamId = streamId,
            name = obj["name"].str().ifBlank { "Channel $streamId" },
            iconUrl = obj["stream_icon"].str().takeIf { it.isNotBlank() },
            categoryId = obj["category_id"].str().takeIf { it.isNotBlank() },
        )
    }
}

/**
 * Normalizes a user-typed IPTV server URL: adds `http://` if no scheme, strips a trailing slash and
 * any accidental `/player_api.php` the user pasted. Returns "" for blank input.
 */
fun normalizeIptvServerUrl(raw: String): String {
    var url = raw.trim()
    if (url.isEmpty()) return ""
    if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
    url = url.removeSuffix("/")
    url = url.removeSuffix("/player_api.php")
    return url.removeSuffix("/")
}

/** The Xtream `player_api.php` URL for [action] (or just login when [action] is null). */
fun xtreamApiUrl(credentials: IptvCredentials, action: String? = null, categoryId: String? = null): String {
    val base = "${credentials.serverUrl}/player_api.php" +
        "?username=${credentials.username.urlEncoded()}&password=${credentials.password.urlEncoded()}"
    return buildString {
        append(base)
        if (action != null) append("&action=$action")
        if (categoryId != null) append("&category_id=${categoryId.urlEncoded()}")
    }
}

/**
 * The playable URL for a live channel. Defaults to `.ts` (MPEG-TS), which libVLC plays natively;
 * some portals also serve HLS (`.m3u8`) via an explicit [extension] override.
 */
fun xtreamLiveStreamUrl(credentials: IptvCredentials, streamId: String, extension: String = "ts"): String =
    "${credentials.serverUrl}/live/${credentials.username.urlEncoded()}/${credentials.password.urlEncoded()}/$streamId.$extension"

private fun String.urlEncoded(): String =
    java.net.URLEncoder.encode(this, "UTF-8").replace("+", "%20")
