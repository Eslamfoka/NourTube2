package com.nourtube.app.iptv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.feature.downloads.DownloadStatus

/**
 * Series detail (Phase 2): shows one series' seasons (as chips) and the selected season's episodes.
 * Tapping an episode navigates to the shared libVLC player (kind = "series") via [onPlayEpisode].
 */
@Composable
fun IptvSeriesDetailScreen(
    onBack: () -> Unit,
    onPlayEpisode: (episodeId: String, ext: String, title: String) -> Unit,
) {
    val vm: IptvSeriesDetailViewModel = hiltViewModel()
    val detailState by vm.detailState.collectAsStateWithLifecycle()
    val selectedSeason by vm.selectedSeasonNumber.collectAsStateWithLifecycle()
    val downloadStatusByEpisodeId by vm.episodeDownloadStatusByEpisodeId.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(vm.seriesName, style = MaterialTheme.typography.titleLarge)
        }

        Box(Modifier.fillMaxSize()) {
            when (val state = detailState) {
                SeriesDetailState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is SeriesDetailState.Error -> Text(state.message, Modifier.align(Alignment.Center))
                is SeriesDetailState.Content -> {
                    val info = state.info
                    val season = selectedSeason
                    Column(Modifier.fillMaxSize()) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(info.seasons, key = { it.seasonNumber }) { s ->
                                FilterChip(
                                    selected = s.seasonNumber == season,
                                    onClick = { vm.selectSeason(s.seasonNumber) },
                                    label = { Text(s.name) },
                                )
                            }
                        }
                        val episodes = info.episodesBySeason[season].orEmpty()
                        if (episodes.isEmpty()) {
                            Box(Modifier.fillMaxSize()) {
                                Text("No episodes in this season.", Modifier.align(Alignment.Center))
                            }
                        } else {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(episodes, key = { it.id }) { episode ->
                                    EpisodeRow(
                                        episode = episode,
                                        downloadStatus = downloadStatusByEpisodeId[episode.id],
                                        onDownload = { vm.downloadEpisode(episode) },
                                        onClick = { onPlayEpisode(episode.id, episode.containerExtension, episode.title) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: IptvEpisode,
    downloadStatus: DownloadStatus?,
    onDownload: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("E${episode.episodeNum}", style = MaterialTheme.typography.labelLarge)
        Text(
            episode.title,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        IconButton(onClick = onDownload) {
            when {
                downloadStatus == null || downloadStatus is DownloadStatus.Failed ->
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = if (downloadStatus is DownloadStatus.Failed) {
                            "Download failed, tap to retry"
                        } else {
                            "Download episode"
                        },
                    )
                downloadStatus is DownloadStatus.Running && downloadStatus.fractionComplete != null ->
                    // See IptvScreen.PosterCard's comment: fractionComplete is declared in
                    // :feature-downloads, so the smart-cast doesn't cross the module boundary -- !! is
                    // safe here regardless (we just checked it).
                    Text("${(downloadStatus.fractionComplete!! * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                downloadStatus == DownloadStatus.Queued || downloadStatus is DownloadStatus.Running ->
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                downloadStatus == DownloadStatus.Succeeded -> Icon(Icons.Filled.DownloadDone, contentDescription = "Downloaded")
            }
        }
    }
}
