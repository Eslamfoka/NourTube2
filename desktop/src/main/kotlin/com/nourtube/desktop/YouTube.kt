package com.nourtube.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import okhttp3.Request as OkRequest
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse

/** A YouTube search hit. */
data class YtResult(val title: String, val url: String, val uploader: String, val durationSec: Long)

/**
 * YouTube search + stream extraction via NewPipeExtractor — the same library the Android app uses,
 * and pure JVM, so it drops straight into the desktop build. Everything is wrapped in `runCatching`:
 * YouTube changes its internals often, and a failed extraction should degrade to "no results / can't
 * play", never crash the app.
 */
object YouTube {
    private val http = OkHttpClient()

    @Volatile
    private var inited = false

    private fun ensureInit() {
        if (inited) return
        synchronized(this) {
            if (!inited) {
                NewPipe.init(OkHttpDownloader(http))
                inited = true
            }
        }
    }

    suspend fun search(query: String): List<YtResult> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInit()
            val extractor = ServiceList.YouTube.getSearchExtractor(query)
            extractor.fetchPage()
            extractor.initialPage.items.filterIsInstance<StreamInfoItem>().map {
                YtResult(
                    title = it.name.orEmpty(),
                    url = it.url,
                    uploader = it.uploaderName.orEmpty(),
                    durationSec = it.duration,
                )
            }
        }.getOrDefault(emptyList())
    }

    /** The YouTube home feed (Trending kiosk). Empty if extraction fails. */
    suspend fun trending(): List<YtResult> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInit()
            val kiosk = ServiceList.YouTube.kioskList.defaultKioskExtractor
            kiosk.fetchPage()
            kiosk.initialPage.items.filterIsInstance<StreamInfoItem>().map {
                YtResult(it.name.orEmpty(), it.url, it.uploaderName.orEmpty(), it.duration)
            }
        }.getOrDefault(emptyList())
    }

    /** Recent videos of a channel (for the bundled Subscriptions). Empty if extraction fails. */
    suspend fun channelVideos(channelUrl: String): List<YtResult> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInit()
            val info = org.schabi.newpipe.extractor.channel.ChannelInfo.getInfo(ServiceList.YouTube, channelUrl)
            val tab = info.tabs.firstOrNull() ?: return@runCatching emptyList()
            val tabInfo = org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo.getInfo(ServiceList.YouTube, tab)
            tabInfo.relatedItems.filterIsInstance<StreamInfoItem>().map {
                YtResult(it.name.orEmpty(), it.url, it.uploaderName.orEmpty(), it.duration)
            }
        }.getOrDefault(emptyList())
    }

    /** A directly-playable (muxed video+audio) URL for [videoUrl], or null if none could be extracted. */
    suspend fun streamUrl(videoUrl: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            ensureInit()
            val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
            info.videoStreams.firstOrNull { !it.content.isNullOrBlank() }?.content
        }.getOrNull()
    }
}

/** NewPipe's HTTP bridge, backed by okhttp. */
private class OkHttpDownloader(private val client: OkHttpClient) : Downloader() {
    override fun execute(request: NpRequest): NpResponse {
        val builder = OkRequest.Builder().url(request.url())
        val data = request.dataToSend()
        if (data != null) builder.method(request.httpMethod(), data.toRequestBody()) else builder.method(request.httpMethod(), null)
        request.headers().forEach { (key, values) -> values.forEach { builder.addHeader(key, it) } }
        client.newCall(builder.build()).execute().use { resp ->
            return NpResponse(
                resp.code,
                resp.message,
                resp.headers.toMultimap(),
                resp.body?.string(),
                resp.request.url.toString(),
            )
        }
    }
}
