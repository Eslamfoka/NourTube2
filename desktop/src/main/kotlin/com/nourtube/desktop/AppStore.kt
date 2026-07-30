package com.nourtube.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A saved favourite channel — enough to re-play it once signed in. */
data class FavoriteChannel(val streamId: String, val name: String)

/** Everything persisted between launches (and what an exported subscription file contains). */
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
 * JSON file under the user's home directory, and the same JSON format is used for export/import so a
 * subscription (login + favourites) can be carried to another PC. Credentials are stored in plain
 * text (a personal-use app, same footing as the Android IPTV login).
 */
object AppStore {
    private val dir = File(System.getProperty("user.home"), ".nourtube-desktop")
    private val file = File(dir, "state.json")

    fun load(): PersistedState = runCatching {
        if (!file.exists()) PersistedState() else fromJson(file.readText())
    }.getOrDefault(PersistedState())

    fun save(state: PersistedState) {
        runCatching {
            dir.mkdirs()
            file.writeText(toJson(state))
        }
    }

    /** Write [state] to an arbitrary file (Settings → Export subscription). */
    fun exportTo(state: PersistedState, target: File) {
        target.writeText(toJson(state))
    }

    /** Read a previously-exported subscription file (Settings → Import subscription). */
    fun importFrom(source: File): PersistedState? =
        runCatching { fromJson(source.readText()) }.getOrNull()

    private fun toJson(state: PersistedState): String {
        val favs = JSONArray()
        state.favorites.forEach { favs.put(JSONObject().put("streamId", it.streamId).put("name", it.name)) }
        return JSONObject()
            .put("server", state.server ?: "")
            .put("username", state.username ?: "")
            .put("password", state.password ?: "")
            .put("favorites", favs)
            .toString(2)
    }

    private fun fromJson(text: String): PersistedState {
        val o = JSONObject(text)
        val favs = o.optJSONArray("favorites")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { FavoriteChannel(it.optString("streamId"), it.optString("name")) }
            }
        }.orEmpty()
        return PersistedState(
            server = o.optString("server").ifBlank { null },
            username = o.optString("username").ifBlank { null },
            password = o.optString("password").ifBlank { null },
            favorites = favs,
        )
    }
}
