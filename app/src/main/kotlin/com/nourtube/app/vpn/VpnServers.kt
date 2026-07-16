package com.nourtube.app.vpn

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * One connectable VPN server (an entry of a country's `config_list`). [ovpnConfig] is the full
 * `.ovpn` file contents that a real OpenVPN engine would consume to establish the tunnel (B6).
 */
data class VpnServerConfig(
    val serverName: String,
    val ovpnConfig: String,
    val type: String,
) {
    val isPremium: Boolean get() = type.equals("premium", ignoreCase = true)
}

/** A country grouping one or more [VpnServerConfig] servers. */
data class VpnCountry(
    val country: String,
    val flag: String,
    val servers: List<VpnServerConfig>,
)

private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
private fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray
private fun JsonElement?.string(): String = (this as? JsonPrimitive)?.contentOrNull ?: ""

/**
 * Pure, dependency-free (no network, no Android) parser for the VPN server API's JSON response, so
 * it's unit-testable in isolation -- the same discipline the rest of this codebase's parsers follow.
 *
 * Accepts the documented shape `{"servers":[{"country","flag","config_list":[{"server_name",
 * "ovpn_config","type"}]}]}`, and tolerates a bare top-level array. It's deliberately defensive:
 * malformed entries, servers with an empty `ovpn_config`, and countries left with no usable servers
 * are dropped rather than throwing, so a small shape change degrades to fewer servers instead of a
 * crash. Returns an empty list on anything it can't parse.
 */
fun parseVpnServers(json: String): List<VpnCountry> {
    val root = runCatching { lenientJson.parseToJsonElement(json) }.getOrNull() ?: return emptyList()
    val serversArray = when (root) {
        is JsonObject -> root["servers"]?.asArrayOrNull()
        is JsonArray -> root
        else -> null
    } ?: return emptyList()

    return serversArray.mapNotNull { element ->
        val country = element.asObjectOrNull() ?: return@mapNotNull null
        val servers = (country["config_list"]?.asArrayOrNull() ?: JsonArray(emptyList())).mapNotNull { entry ->
            val server = entry.asObjectOrNull() ?: return@mapNotNull null
            val ovpn = server["ovpn_config"].string()
            if (ovpn.isBlank()) return@mapNotNull null
            VpnServerConfig(
                serverName = server["server_name"].string().ifBlank { "Server" },
                ovpnConfig = ovpn,
                type = server["type"].string().ifBlank { "free" },
            )
        }
        if (servers.isEmpty()) return@mapNotNull null
        VpnCountry(
            country = country["country"].string().ifBlank { "Unknown" },
            flag = country["flag"].string(),
            servers = servers,
        )
    }
}
