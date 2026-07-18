package com.nourtube.app.iptv

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/** [androidx.work.Data] keys shared between [IptvDownloadManagerImpl] and [IptvDownloadWorker]. */
internal const val KEY_IPTV_DOWNLOAD_URL = "iptvDownloadUrl"
internal const val KEY_IPTV_DOWNLOAD_TITLE = "iptvDownloadTitle"
internal const val KEY_IPTV_COMPLETED_SEGMENTS = "iptvCompletedSegments"
internal const val KEY_IPTV_TOTAL_SEGMENTS = "iptvTotalSegments"
internal const val KEY_IPTV_RANGE_START_MS = "iptvRangeStartMs"
internal const val KEY_IPTV_RANGE_END_MS = "iptvRangeEndMs"

/** True when the URL is a plain direct file (browser download) rather than an HLS stream (Round 9). */
internal const val KEY_IPTV_DIRECT_FILE = "iptvDirectFile"

/**
 * Downloads a movie/series-episode from its HLS stream and saves it as one playable `.ts` file into
 * the shared Movies/NourTubeDownloads directory via `MediaStore` (scoped storage, no
 * `WRITE_EXTERNAL_STORAGE` needed -- same policy [com.nourtube.app.feature.downloads.DownloadWorker]
 * follows).
 *
 * VOD here is served as HLS, not a plain file (confirmed on-device: `/movie/.../id.mp4` redirects to
 * an `index.m3u8`) -- see [HlsPlaylist]'s KDoc. MPEG-TS segments are a continuous packet stream
 * designed to be joined by simple byte concatenation, so this: (1) fetches the initial URL,
 * following redirects itself (rather than `instanceFollowRedirects`) so the *final* URL is known --
 * relative segment/variant URIs must resolve against wherever the playlist actually lives, not the
 * original request URL; (2) if that's an HLS *master* playlist, resolves and fetches the first
 * variant *media* playlist; (3) downloads every segment in order, writing each directly into the
 * output stream -- no remuxing needed, no need to buffer the whole file in memory.
 */
@HiltWorker
class IptvDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val playUrl = inputData.getString(KEY_IPTV_DOWNLOAD_URL) ?: return Result.failure()
        val title = inputData.getString(KEY_IPTV_DOWNLOAD_TITLE) ?: "NourTube Download"

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return Result.failure()

        // Round 9 browser download: a plain direct file (mp4/webm from a web page's <video>) isn't
        // an HLS playlist, so it's copied byte-for-byte rather than parsed as segments.
        if (inputData.getBoolean(KEY_IPTV_DIRECT_FILE, false)) return downloadDirectFile(playUrl, title)

        val mediaPlaylist = runCatching { resolveMediaPlaylist(playUrl) }.getOrNull() ?: return Result.failure()
        // Part download (redesign T12): a non-zero range keeps only the segments overlapping
        // [start, end]; an empty selection (range past the stream's end) fails rather than writing
        // a zero-byte file.
        val rangeStartMs = inputData.getLong(KEY_IPTV_RANGE_START_MS, 0L)
        val rangeEndMs = inputData.getLong(KEY_IPTV_RANGE_END_MS, 0L)
        val segments = if (rangeStartMs > 0L || rangeEndMs > 0L) {
            filterHlsSegmentsByRange(
                parseHlsSegmentsWithDurations(mediaPlaylist.body, mediaPlaylist.url),
                rangeStartMs,
                rangeEndMs,
            )
        } else {
            parseHlsMediaPlaylistSegments(mediaPlaylist.body, mediaPlaylist.url)
        }
        if (segments.isEmpty()) return Result.failure()

        val resolver = applicationContext.contentResolver
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, iptvDownloadFileName(title, System.currentTimeMillis()))
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$DOWNLOADS_SUBDIRECTORY")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp2t")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues) ?: return Result.failure()

        val output = resolver.openOutputStream(uri) ?: run {
            resolver.delete(uri, null, null)
            return Result.failure()
        }

        return try {
            output.use { out ->
                for ((index, segmentUrl) in segments.withIndex()) {
                    if (isStopped) throw IOException("download cancelled")
                    downloadSegmentTo(segmentUrl, out)
                    setProgress(
                        workDataOf(KEY_IPTV_COMPLETED_SEGMENTS to index + 1, KEY_IPTV_TOTAL_SEGMENTS to segments.size),
                    )
                }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            Result.success()
        } catch (e: IOException) {
            // A too-short/incomplete .ts file from a failed mid-download isn't worth keeping.
            resolver.delete(uri, null, null)
            if (isStopped) Result.failure() else Result.retry()
        }
    }

    /**
     * Downloads a plain direct video file (Round 9 browser download): streams [url]'s bytes into an
     * .mp4 MediaStore entry in Movies/NourTubeDownloads, following redirects. Progress is
     * byte-based (indeterminate if the server sends no Content-Length).
     */
    private suspend fun downloadDirectFile(url: String, title: String): Result = withContext(Dispatchers.IO) {
        val resolver = applicationContext.contentResolver
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, iptvDownloadFileName(title, System.currentTimeMillis()))
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$DOWNLOADS_SUBDIRECTORY")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
            ?: return@withContext Result.failure()
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: run {
            resolver.delete(uri, null, null)
            return@withContext Result.failure()
        }
        connection.apply {
            connectTimeout = SEGMENT_TIMEOUT_MILLIS
            readTimeout = SEGMENT_TIMEOUT_MILLIS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) NourTube")
        }
        try {
            if (connection.responseCode !in 200..299) {
                resolver.delete(uri, null, null)
                return@withContext Result.failure()
            }
            val total = connection.contentLengthLong
            val out = resolver.openOutputStream(uri) ?: run {
                resolver.delete(uri, null, null)
                return@withContext Result.failure()
            }
            out.use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(BUFFER_SIZE_BYTES)
                    var readTotal = 0L
                    while (true) {
                        if (isStopped) throw IOException("download cancelled")
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        readTotal += read
                        if (total > 0) {
                            setProgress(
                                workDataOf(
                                    KEY_IPTV_COMPLETED_SEGMENTS to (readTotal * 100 / total).toInt(),
                                    KEY_IPTV_TOTAL_SEGMENTS to 100,
                                ),
                            )
                        }
                    }
                }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            Result.success()
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            if (isStopped) Result.failure() else Result.retry()
        } finally {
            connection.disconnect()
        }
    }

    /** Resolves [url] to the actual *media* playlist to download segments from, following redirects and one level of master-playlist variant selection. */
    private suspend fun resolveMediaPlaylist(url: String): FetchedPlaylist {
        val fetched = fetchPlaylistFollowingRedirects(url)
        val variantUrl = resolveHlsVariantPlaylistUrl(fetched.body, fetched.url) ?: return fetched
        return fetchPlaylistFollowingRedirects(variantUrl)
    }

    private suspend fun downloadSegmentTo(segmentUrl: String, out: OutputStream) = withContext(Dispatchers.IO) {
        val connection = URL(segmentUrl).openConnection() as HttpURLConnection
        connection.apply {
            connectTimeout = SEGMENT_TIMEOUT_MILLIS
            readTimeout = SEGMENT_TIMEOUT_MILLIS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "IPTVSmartersPro")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("segment fetch failed: HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { input -> input.copyTo(out, BUFFER_SIZE_BYTES) }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Fetches [url]'s body as text, following HTTP redirects manually (not via
     * `instanceFollowRedirects`) so the *final* URL actually serving the playlist is captured --
     * needed to resolve any relative segment/variant URIs inside it.
     */
    private suspend fun fetchPlaylistFollowingRedirects(url: String): FetchedPlaylist = withContext(Dispatchers.IO) {
        var currentUrl = url
        repeat(MAX_REDIRECTS) {
            val connection = URL(currentUrl).openConnection() as HttpURLConnection
            connection.apply {
                connectTimeout = SEGMENT_TIMEOUT_MILLIS
                readTimeout = SEGMENT_TIMEOUT_MILLIS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "IPTVSmartersPro")
            }
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("redirect with no Location header")
                    currentUrl = URL(URL(currentUrl), location).toString()
                    return@repeat
                }
                if (code !in 200..299) throw IOException("playlist fetch failed: HTTP $code")
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                return@withContext FetchedPlaylist(currentUrl, body)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("too many redirects fetching playlist")
    }

    private data class FetchedPlaylist(val url: String, val body: String)

    private companion object {
        const val SEGMENT_TIMEOUT_MILLIS = 20_000
        const val BUFFER_SIZE_BYTES = 8 * 1024
        const val MAX_REDIRECTS = 5
        const val DOWNLOADS_SUBDIRECTORY = "NourTubeDownloads"
    }
}
