package com.nourtube.app.iptv

import android.content.Context
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nourtube.app.feature.downloads.DownloadKind
import com.nourtube.app.feature.downloads.DownloadRegistry
import com.nourtube.app.feature.downloads.DownloadStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * UI-facing abstraction over the [IptvDownloadWorker] WorkManager job -- mirrors
 * [com.nourtube.app.feature.downloads.DownloadManager]'s shape exactly (down to reusing its
 * [DownloadStatus] sealed class) but scoped to a plain playable URL + title rather than a
 * videoId+StreamResolver, since IPTV movies/episodes are already directly playable URLs
 * ([IptvSource.movieUrl]/[IptvSource.episodeUrl]) with no separate resolve step.
 */
interface IptvDownloadManager {
    /** Enqueues a download of the HLS stream at [url] (saved using [title] for the filename); returns the WorkManager job id. */
    fun enqueueDownload(url: String, title: String): UUID

    /**
     * Part download (redesign T12): like [enqueueDownload] but limited to the segments overlapping
     * `[startMs, endMs]` (endMs <= 0 = to the end). The default delegates to the full download and
     * IGNORES the range — only there so test fakes need no update; the production WorkManager impl
     * overrides it properly.
     */
    fun enqueueDownload(url: String, title: String, startMs: Long, endMs: Long): UUID =
        enqueueDownload(url, title)

    /**
     * Direct-file download (Round 9 browser download): copies a plain video URL (mp4/webm from a
     * web page) byte-for-byte rather than treating it as HLS. Default delegates to [enqueueDownload]
     * so test fakes need no update; the production impl passes the direct-file flag to the worker.
     */
    fun enqueueDirectDownload(url: String, title: String): UUID = enqueueDownload(url, title)

    /** Observes the status of the job previously returned by [enqueueDownload]. */
    fun observeDownload(workId: UUID): Flow<DownloadStatus>
}

@Singleton
class WorkManagerIptvDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: DownloadRegistry,
    private val links: com.nourtube.app.feature.downloads.ytdlp.YtDlpDownloads,
) : IptvDownloadManager {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    override fun enqueueDownload(url: String, title: String): UUID =
        enqueueDownload(url, title, startMs = 0, endMs = 0)

    override fun enqueueDownload(url: String, title: String, startMs: Long, endMs: Long): UUID {
        // Whole movies/episodes go through the link-download engine (yt-dlp): pause/resume, speed
        // limit, Wi-Fi only, the Download Manager's controls. Xtream portals only serve their
        // player's User-Agent. A part download (a time range) stays on IptvDownloadWorker, which
        // knows how to pick the HLS segments in that window.
        if (startMs <= 0L && endMs <= 0L) {
            return links.enqueueDirect(url, title, userAgent = IPTV_USER_AGENT, kind = DownloadKind.STREAM)
        }
        val request = OneTimeWorkRequestBuilder<IptvDownloadWorker>()
            .setInputData(
                workDataOf(
                    KEY_IPTV_DOWNLOAD_URL to url,
                    KEY_IPTV_DOWNLOAD_TITLE to title,
                    KEY_IPTV_RANGE_START_MS to startMs,
                    KEY_IPTV_RANGE_END_MS to endMs,
                ),
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        workManager.enqueue(request)
        // Round 21: an HLS/movie/episode stream download — remember it for the Download Manager.
        registry.record(request.id, title, DownloadKind.STREAM)
        return request.id
    }

    // A direct file (TikTok / resolver / browser): also the link-download engine, so it can pause.
    override fun enqueueDirectDownload(url: String, title: String): UUID =
        links.enqueueDirect(url, title, userAgent = null, kind = DownloadKind.FILE)

    override fun observeDownload(workId: UUID): Flow<DownloadStatus> =
        workManager.getWorkInfoByIdFlow(workId).map { it.toDownloadStatus() }
}

private fun WorkInfo?.toDownloadStatus(): DownloadStatus {
    val info = this ?: return DownloadStatus.Queued
    return when (info.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadStatus.Queued
        WorkInfo.State.RUNNING -> DownloadStatus.Running(fractionComplete = info.segmentProgressFraction())
        WorkInfo.State.SUCCEEDED -> DownloadStatus.Succeeded
        WorkInfo.State.CANCELLED -> DownloadStatus.Failed(cancelled = true)
        WorkInfo.State.FAILED -> DownloadStatus.Failed(cancelled = false)
    }
}

private fun WorkInfo.segmentProgressFraction(): Float? {
    // Link-download jobs report 0..1000 under the byte keys (YtDlpDownloadWorker).
    val bytesTotal = progress.getLong("totalBytes", -1L)
    val bytesDone = progress.getLong("bytesDownloaded", -1L)
    if (bytesTotal > 0 && bytesDone >= 0) return (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
    val total = progress.getInt(KEY_IPTV_TOTAL_SEGMENTS, -1)
    val completed = progress.getInt(KEY_IPTV_COMPLETED_SEGMENTS, -1)
    if (total <= 0 || completed < 0) return null
    return (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

/**
 * No-op [IptvDownloadManager] used as [IptvViewModel]'s constructor default, so the ViewModel's
 * existing unit tests need no download wiring. Hilt always injects the real
 * [WorkManagerIptvDownloadManager] in production (it supplies every constructor arg, ignoring
 * defaults).
 */
class InMemoryIptvDownloadManager : IptvDownloadManager {
    override fun enqueueDownload(url: String, title: String): UUID = UUID.randomUUID()
    override fun observeDownload(workId: UUID): Flow<DownloadStatus> = flowOf(DownloadStatus.Queued)
}

/** Xtream portals refuse other agents (the old worker sends the same one). */
private const val IPTV_USER_AGENT = "IPTVSmartersPro"
