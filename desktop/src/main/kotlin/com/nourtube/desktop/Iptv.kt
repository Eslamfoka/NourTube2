package com.nourtube.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** An Xtream Codes IPTV account, the same shape the Android app uses. */
data class IptvCredentials(val serverUrl: String, val username: String, val password: String)

/** A live-TV category (Xtream `get_live_categories`). */
data class IptvCategory(val id: String, val name: String)

/** A live channel (Xtream `get_live_streams`). */
data class IptvChannel(val streamId: String, val name: String, val icon: String?, val categoryId: String?)

/**
 * Talks to an Xtream Codes panel — the protocol behind Nour TV — over its `player_api.php` endpoint,
 * mirroring the Android app: login, live categories, live streams, and the
 * `/live/<user>/<pass>/<id>.ts` playback URL. Pure HTTP + JSON (okhttp + org.json); no Android types,
 * so it drops straight into the desktop build.
 */
object XtreamClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Normalize what the user typed into a base URL: add a scheme if missing, drop a trailing slash. */
    fun normalizeServer(raw: String): String {
        val t = raw.trim().trimEnd('/')
        return if (t.startsWith("http://") || t.startsWith("https://")) t else "http://$t"
    }

    /** The playable URL for [streamId] — `<server>/live/<user>/<pass>/<id>.ts`. */
    fun streamUrl(c: IptvCredentials, streamId: String, extension: String = "ts"): String =
        "${c.serverUrl}/live/${enc(c.username)}/${enc(c.password)}/$streamId.$extension"

    /** True if the panel accepts the credentials and the account is active. */
    suspend fun login(c: IptvCredentials): Boolean = withContext(Dispatchers.IO) {
        val body = get(playerApi(c, null)) ?: return@withContext false
        runCatching {
            val info = JSONObject(body).optJSONObject("user_info") ?: return@runCatching false
            info.optInt("auth", 0) == 1 && !info.optString("status").equals("Banned", ignoreCase = true)
        }.getOrDefault(false)
    }

    suspend fun liveCategories(c: IptvCredentials): List<IptvCategory> = withContext(Dispatchers.IO) {
        val body = get(playerApi(c, "get_live_categories")) ?: return@withContext emptyList()
        runCatching {
            JSONArray(body).mapObjects { IptvCategory(it.optString("category_id"), it.optString("category_name")) }
        }.getOrDefault(emptyList())
    }

    suspend fun liveChannels(c: IptvCredentials, categoryId: String): List<IptvChannel> =
        withContext(Dispatchers.IO) {
            val url = playerApi(c, "get_live_streams", "&category_id=${enc(categoryId)}")
            val body = get(url) ?: return@withContext emptyList()
            runCatching {
                JSONArray(body).mapObjects {
                    IptvChannel(
                        streamId = it.opt("stream_id")?.toString().orEmpty(),
                        name = it.optString("name"),
                        icon = it.optString("stream_icon").takeIf { s -> s.isNotBlank() },
                        categoryId = it.optString("category_id").takeIf { s -> s.isNotBlank() },
                    )
                }.filter { it.streamId.isNotBlank() }
            }.getOrDefault(emptyList())
        }

    private fun playerApi(c: IptvCredentials, action: String?, extra: String = ""): String {
        val base = "${c.serverUrl}/player_api.php?username=${enc(c.username)}&password=${enc(c.password)}"
        return if (action == null) base else "$base&action=$action$extra"
    }

    private fun get(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }.getOrNull()

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private inline fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
        (0 until length()).mapNotNull { i -> optJSONObject(i)?.let(transform) }
}

/**
 * The bundled Nour TV account for the **shared** build (like the Android `BundledIptvAccount`). Left
 * empty here so no credentials sit in the public repo; wiring the real account (obfuscated, as on
 * Android) is a follow-up. Until then both flavors log in manually.
 */
fun bundledCredentials(): IptvCredentials? = null
