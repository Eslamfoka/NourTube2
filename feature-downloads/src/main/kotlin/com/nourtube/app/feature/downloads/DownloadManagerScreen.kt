package com.nourtube.app.feature.downloads

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.UUID
import javax.inject.Inject
import androidx.compose.ui.res.stringResource
import com.nourtube.app.feature.downloads.ytdlp.messageRes

/** A registry entry paired with its LIVE WorkManager status (Round 21 Download Manager). */
data class DownloadManagerItem(val entry: DownloadEntry, val status: DownloadStatus)

/**
 * Backs the unified Download Manager screen: the persistent [DownloadRegistry] joined with each
 * job's live [WorkManager] status, so one list shows every download (YouTube / IPTV / external)
 * with real-time progress. Cancel stops an in-flight job; remove forgets a finished/failed one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DownloadManagerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: DownloadRegistry,
) : ViewModel() {

    private val workManager get() = WorkManager.getInstance(context)

    val items: StateFlow<List<DownloadManagerItem>> = registry.entries.flatMapLatest { entries ->
        if (entries.isEmpty()) {
            flowOf(emptyList())
        } else {
            // One WorkInfo flow per entry, combined into a single list that re-emits on any change.
            combine(
                entries.map { entry ->
                    workManager.getWorkInfoByIdFlow(UUID.fromString(entry.workId))
                        .map { info -> DownloadManagerItem(entry, info.toStatus()) }
                },
            ) { it.toList() }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Cancels an in-flight job and forgets it. */
    fun cancel(workId: String) {
        workManager.cancelWorkById(UUID.fromString(workId))
        registry.remove(workId)
    }

    /** Forgets a finished/failed entry from the list (the saved file, if any, is untouched). */
    fun remove(workId: String) {
        registry.remove(workId)
    }
}

/**
 * WorkManager status for the manager list. A null [WorkInfo] means WorkManager has pruned the job —
 * which only happens after it finished — so we treat null as [DownloadStatus.Succeeded] ("Saved").
 */
private fun WorkInfo?.toStatus(): DownloadStatus {
    val info = this ?: return DownloadStatus.Succeeded
    return when (info.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadStatus.Queued
        WorkInfo.State.RUNNING -> DownloadStatus.Running(fractionComplete = info.anyProgressFraction())
        WorkInfo.State.SUCCEEDED -> DownloadStatus.Succeeded
        WorkInfo.State.CANCELLED -> DownloadStatus.Failed(cancelled = true)
        WorkInfo.State.FAILED -> DownloadStatus.Failed(
            cancelled = false,
            reasonRes = com.nourtube.app.feature.downloads.ytdlp.ytDlpFailureOrNull(
                info.outputData.getString(com.nourtube.app.feature.downloads.ytdlp.YtDlpDownloadWorker.KEY_YTDLP_FAILURE),
            )?.messageRes(),
        )
    }
}

/** Reads whichever progress the two workers report (byte-based for YouTube, segment-based for IPTV). */
private fun WorkInfo.anyProgressFraction(): Float? {
    val bytesTotal = progress.getLong(KEY_TOTAL_BYTES, -1L)
    val bytesDone = progress.getLong(KEY_BYTES_DOWNLOADED, -1L)
    if (bytesTotal > 0 && bytesDone >= 0) return (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
    // The IPTV worker's segment-progress keys live in :app, which this module can't reference, so
    // read them by their literal names (must match IptvDownloadWorker's KEY_IPTV_*_SEGMENTS).
    val segTotal = progress.getInt("iptvTotalSegments", -1)
    val segDone = progress.getInt("iptvCompletedSegments", -1)
    if (segTotal > 0 && segDone >= 0) return (segDone.toFloat() / segTotal).coerceIn(0f, 1f)
    return null
}

@Composable
fun DownloadManagerScreen(
    onBack: () -> Unit,
    /** Opens the WhatsApp status/chat-media saver, which saves into this same downloads folder. */
    onOpenWhatsAppSaver: () -> Unit = {},
    /** Opens "Download from a link" (yt-dlp: paste any public video link and pick a quality). */
    onOpenLinkDownload: () -> Unit = {},
    viewModel: DownloadManagerViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.dl_back))
            }
            Text(
                stringResource(R.string.dl_manager_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onOpenLinkDownload) {
                Icon(Icons.Filled.Link, contentDescription = stringResource(R.string.ytdl_open_link))
            }
            // The WhatsApp saver writes into this same folder, so it belongs here as well as on the
            // TikTok tab — this is where the owner comes looking for saved media.
            IconButton(onClick = onOpenWhatsAppSaver) {
                Icon(
                    Icons.Filled.Bookmark,
                    contentDescription = stringResource(R.string.dl_whatsapp_saver),
                    tint = androidx.compose.ui.graphics.Color(0xFF25D366),
                )
            }
        }

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.dl_none_yet),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(items, key = { it.entry.workId }) { item ->
                    DownloadManagerRow(
                        item = item,
                        onCancel = { viewModel.cancel(item.entry.workId) },
                        onRemove = { viewModel.remove(item.entry.workId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadManagerRow(
    item: DownloadManagerItem,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            text = item.entry.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val status = item.status
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.dl_kind_and_status, kindLabel(item.entry.kind), statusLabel(status)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // weight: a long failure reason wraps instead of pushing Cancel/Remove off screen.
                modifier = Modifier.weight(1f),
            )
            // In-flight jobs offer Cancel; terminal ones offer Remove.
            when (status) {
                is DownloadStatus.Queued, is DownloadStatus.Running ->
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.dl_cancel)) }
                else ->
                    TextButton(onClick = onRemove) { Text(stringResource(R.string.dl_remove)) }
            }
        }
        val running = status as? DownloadStatus.Running
        if (running != null) {
            val fraction = running.fractionComplete
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** `@Composable` because these four labels are translated string resources now. */
@Composable
private fun kindLabel(kind: DownloadKind): String = when (kind) {
    DownloadKind.VIDEO -> stringResource(R.string.dl_kind_video)
    DownloadKind.AUDIO -> stringResource(R.string.dl_kind_audio)
    DownloadKind.STREAM -> stringResource(R.string.dl_kind_stream)
    DownloadKind.FILE -> stringResource(R.string.dl_kind_file)
}

/** `@Composable` for the same reason as [kindLabel]. */
@Composable
private fun statusLabel(status: DownloadStatus): String = when (status) {
    is DownloadStatus.Queued -> stringResource(R.string.dl_status_queued)
    is DownloadStatus.Running -> status.fractionComplete
        ?.let { stringResource(R.string.dl_status_downloading_pct, (it * 100).toInt()) }
        ?: stringResource(R.string.dl_status_downloading)
    is DownloadStatus.Succeeded -> stringResource(R.string.dl_status_saved)
    is DownloadStatus.Failed -> when {
        status.cancelled -> stringResource(R.string.dl_status_cancelled)
        status.reasonRes != null -> stringResource(R.string.dl_status_failed) + " — " + stringResource(status.reasonRes)
        else -> stringResource(R.string.dl_status_failed)
    }
}
