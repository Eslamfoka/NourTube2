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

/** A VOD movie (Xtream `get_vod_streams`). */
data class IptvMovie(val streamId: String, val name: String, val poster: String?, val ext: String)

/** A series (Xtream `get_series`). */
data class IptvSeries(val seriesId: String, val name: String, val cover: String?)

/** One episode of a series (from `get_series_info`). */
data class IptvEpisode(val id: String, val title: String, val season: String, val ext: String)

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

    // --- VOD (movies) ---

    suspend fun vodCategories(c: IptvCredentials): List<IptvCategory> =
        fetchCategories(c, "get_vod_categories")

    suspend fun vodStreams(c: IptvCredentials, categoryId: String): List<IptvMovie> = withContext(Dispatchers.IO) {
        val body = get(playerApi(c, "get_vod_streams", "&category_id=${enc(categoryId)}")) ?: return@withContext emptyList()
        runCatching {
            JSONArray(body).mapObjects {
                IptvMovie(
                    streamId = it.opt("stream_id")?.toString().orEmpty(),
                    name = it.optString("name"),
                    poster = it.optString("stream_icon").takeIf { s -> s.isNotBlank() },
                    ext = it.optString("container_extension").ifBlank { "mp4" },
                )
            }.filter { it.streamId.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun movieUrl(c: IptvCredentials, streamId: String, ext: String): String =
        "${c.serverUrl}/movie/${enc(c.username)}/${enc(c.password)}/$streamId.$ext"

    // --- Series ---

    suspend fun seriesCategories(c: IptvCredentials): List<IptvCategory> =
        fetchCategories(c, "get_series_categories")

    suspend fun seriesList(c: IptvCredentials, categoryId: String): List<IptvSeries> = withContext(Dispatchers.IO) {
        val body = get(playerApi(c, "get_series", "&category_id=${enc(categoryId)}")) ?: return@withContext emptyList()
        runCatching {
            JSONArray(body).mapObjects {
                IptvSeries(
                    seriesId = it.opt("series_id")?.toString().orEmpty(),
                    name = it.optString("name"),
                    cover = it.optString("cover").takeIf { s -> s.isNotBlank() },
                )
            }.filter { it.seriesId.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    /** Flattened episodes for a series, in season then episode order. */
    suspend fun seriesEpisodes(c: IptvCredentials, seriesId: String): List<IptvEpisode> = withContext(Dispatchers.IO) {
        val body = get(playerApi(c, "get_series_info", "&series_id=${enc(seriesId)}")) ?: return@withContext emptyList()
        runCatching {
            val episodes = JSONObject(body).optJSONObject("episodes") ?: return@runCatching emptyList()
            val out = mutableListOf<IptvEpisode>()
            episodes.keys().forEach { season ->
                val arr = episodes.optJSONArray(season) ?: return@forEach
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    val id = e.opt("id")?.toString().orEmpty()
                    if (id.isBlank()) continue
                    out += IptvEpisode(
                        id = id,
                        title = e.optString("title").ifBlank { "Episode ${e.opt("episode_num") ?: ""}" },
                        season = season,
                        ext = e.optString("container_extension").ifBlank { "mp4" },
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun episodeUrl(c: IptvCredentials, episodeId: String, ext: String): String =
        "${c.serverUrl}/series/${enc(c.username)}/${enc(c.password)}/$episodeId.$ext"

    private suspend fun fetchCategories(c: IptvCredentials, action: String): List<IptvCategory> = withContext(Dispatchers.IO) {
        val body = get(playerApi(c, action)) ?: return@withContext emptyList()
        runCatching {
            JSONArray(body).mapObjects { IptvCategory(it.optString("category_id"), it.optString("category_name")) }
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
 * The bundled Nour TV account for the **shared** build, so people handed that build never see a
 * sign-in screen — the desktop mirror of the Android `BundledIptvAccount`. The `personal` build
 * returns null and keeps the normal login.
 *
 * Same honest footing as Android: these credentials are NOT secret and cannot be. The XOR below only
 * keeps them out of a plain `strings` dump — a speed bump, not a lock. The bytes are identical to the
 * ones already committed in the Android `shared` source, so this adds no new exposure. Real
 * protection is account-side (a separate line that can't change its own password).
 */
fun bundledCredentials(): IptvCredentials? =
    if (!BuildFlavor.isShared) {
        null
    } else {
        IptvCredentials(
            serverUrl = deobfuscate(BUNDLED_SERVER),
            username = deobfuscate(BUNDLED_USER),
            password = deobfuscate(BUNDLED_PASS),
        )
    }

private const val BUNDLED_KEY: Int = 0x5A
private val BUNDLED_SERVER = byteArrayOf(
    0x32, 0x2e, 0x2e, 0x2a, 0x60, 0x75, 0x75, 0x34, 0x2c, 0x68, 0x3f, 0x3d, 0x23, 0x74, 0x39, 0x35, 0x37,
)
private val BUNDLED_USER = byteArrayOf(0x2f, 0x33, 0x6b, 0x6f, 0x69, 0x6f, 0x69, 0x6a, 0x6a)
private val BUNDLED_PASS = byteArrayOf(0x2f, 0x33, 0x68, 0x6f, 0x6c, 0x62, 0x6a, 0x62, 0x6d)

private fun deobfuscate(bytes: ByteArray): String =
    String(ByteArray(bytes.size) { (bytes[it].toInt() xor BUNDLED_KEY).toByte() }, Charsets.US_ASCII)
