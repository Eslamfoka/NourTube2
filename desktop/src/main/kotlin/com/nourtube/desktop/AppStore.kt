package com.nourtube.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A saved favourite channel — enough to re-play it once signed in. */
data class FavoriteChannel(val streamId: String, val name: String)

/** Everything persisted between launches. */
data class PersistedState(
    val server: String? = null,
    val username: String? = null,
    val password: String? = null,
    val favorites: List<FavoriteChannel> = emptyList(),
) {
    fun credentials(): IptvCredentials? =
        if (!server.isNullOrBlank() && !username.isNullOrBlank() && password != null)
            IptvCredentials(server, username, password) else null
}

/**
 * Local persistence for the desktop app — the equivalent of the Android app's DataStore. A single
 * JSON file under the user's home directory. The IPTV login is stored in plain text (a personal-use
 * app, same footing as the Android build's IPTV login); the file never leaves this machine.
 */
object AppStore {
    private val dir = File(System.getProperty("user.home"), ".nourtube-desktop")
    private val file = File(dir, "state.json")

    fun load(): PersistedState = runCatching {
        if (!file.exists()) return PersistedState()
        val o = JSONObject(file.readText())
        val favs = o.optJSONArray("favorites")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { FavoriteChannel(it.optString("streamId"), it.optString("name")) }
            }
        }.orEmpty()
        PersistedState(
            server = o.optString("server").ifBlank { null },
            username = o.optString("username").ifBlank { null },
            password = o.optString("password").ifBlank { null },
            favorites = favs,
        )
    }.getOrDefault(PersistedState())

    fun save(state: PersistedState) {
        runCatching {
            dir.mkdirs()
            val favs = JSONArray()
            state.favorites.forEach { favs.put(JSONObject().put("streamId", it.streamId).put("name", it.name)) }
            val o = JSONObject()
                .put("server", state.server ?: "")
                .put("username", state.username ?: "")
                .put("password", state.password ?: "")
                .put("favorites", favs)
            file.writeText(o.toString(2))
        }
    }
}
