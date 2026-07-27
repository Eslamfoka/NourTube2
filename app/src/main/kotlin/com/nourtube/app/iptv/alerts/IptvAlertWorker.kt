package com.nourtube.app.iptv.alerts

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nourtube.app.iptv.IptvChannel
import com.nourtube.app.iptv.IptvCredentialStore
import com.nourtube.app.iptv.IptvFavoritesStore
import com.nourtube.app.iptv.IptvHistoryStore
import com.nourtube.app.iptv.IptvPositionStore
import com.nourtube.app.iptv.IptvSourceFactory
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

/**
 * How many watched series are re-checked per run. Each one costs a `get_series_info` call, and the
 * owner's portal is not fast — checking the most recently watched handful covers "the show I'm in
 * the middle of" without turning every wake-up into a minutes-long scrape.
 */
private const val MAX_SERIES_PER_RUN = 12

/** Live channels whose EPG is scanned for fixtures: favourites first, then recently watched. */
private const val MAX_CHANNELS_PER_RUN = 15

/**
 * The periodic check behind Live TV notifications (R27, owner's request): new episodes of series
 * they're watching, newly added films, and football fixtures about to kick off.
 *
 * **Everything it reports is scoped to what the owner already engages with**, which is what keeps it
 * from being noise: episodes only for series with a saved playback position, fixtures only on
 * channels they've favourited or watched. Newly added films are the one portal-wide check, capped
 * per run.
 *
 * Each run is independent and best-effort. A portal timeout, a series that 404s, a channel with no
 * EPG — all are skipped rather than failing the run, because a single bad entry must not cost the
 * owner every other alert in that cycle.
 */
@HiltWorker
class IptvAlertWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val credentialStore: IptvCredentialStore,
    private val sourceFactory: IptvSourceFactory,
    private val positionStore: IptvPositionStore,
    private val favoritesStore: IptvFavoritesStore,
    private val historyStore: IptvHistoryStore,
    private val alertStore: IptvAlertStore,
    private val notifier: IptvAlertNotifier,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val credentials = credentialStore.credentials.first() ?: return Result.success()
        val source = runCatching { sourceFactory.create(credentials) }.getOrNull() ?: return Result.success()
        val nowSeconds = System.currentTimeMillis() / 1000

        runCatching { checkWatchedSeries(source) }
        runCatching { checkNewMovies(source) }
        runCatching { checkFixtures(source, nowSeconds) }

        return Result.success()
    }

    /**
     * New episodes of series the owner is part-way through.
     *
     * "Watching" means a saved playback position with a series id — the same signal Continue
     * Watching uses, so it needs no new bookkeeping and matches what the owner would call "the show
     * I'm on". The first sighting of a series records a baseline and says nothing; announcing every
     * episode of a show on the run you first notice it would be the opposite of useful.
     */
    private suspend fun checkWatchedSeries(source: com.nourtube.app.iptv.IptvSource) {
        val watched = positionStore.positions.first()
            .filter { it.seriesId.isNotBlank() }
            .sortedByDescending { it.updatedAt }
            .distinctBy { it.seriesId }
            .take(MAX_SERIES_PER_RUN)
        if (watched.isEmpty()) return

        val previous = alertStore.seriesCounts()
        val updated = previous.toMutableMap()

        watched.forEach { position ->
            val info = runCatching { source.seriesInfo(position.seriesId) }.getOrNull() ?: return@forEach
            val episodes = info.episodesBySeason.values.flatten()
            if (episodes.isEmpty()) return@forEach
            updated[position.seriesId] = episodes.size

            val gained = newEpisodeCount(previous[position.seriesId] ?: 0, episodes.size) ?: return@forEach
            val latest = episodes.maxByOrNull { it.episodeNum }
            notifier.notifyNewEpisodes(
                NewEpisodeAlert(
                    seriesId = position.seriesId,
                    seriesName = position.title,
                    coverUrl = position.posterUrl.orEmpty(),
                    newEpisodeCount = gained,
                    latestLabel = latest?.let { "S${it.seasonNumber}E${it.episodeNum}" }.orEmpty(),
                ),
            )
        }
        alertStore.putSeriesCounts(updated)
    }

    /**
     * Films added to the portal since the last run.
     *
     * The baseline is stored even when nothing is announced, so a fresh install records "everything
     * up to now is old" rather than announcing the entire catalogue on its first wake-up.
     */
    private suspend fun checkNewMovies(source: com.nourtube.app.iptv.IptvSource) {
        val movies = runCatching { source.vodStreams(null) }.getOrNull().orEmpty()
        if (movies.isEmpty()) return

        val since = alertStore.lastMovieSeen()
        newMoviesSince(movies, since).forEach(notifier::notifyNewMovie)
        // Always advance the watermark — including on the first run, which reports nothing.
        newestAddedTimestamp(movies).takeIf { it > since }?.let { alertStore.putLastMovieSeen(it) }
    }

    /**
     * Fixtures about to start on channels the owner watches.
     *
     * Favourites lead, then recent history, because those are the channels whose matches they care
     * about — scanning the whole portal's EPG would be both slow and mostly irrelevant.
     * [IptvAlertStore.claimUnnotifiedMatches] is what stops a kick-off inside the polling window
     * being announced on two consecutive runs.
     */
    private suspend fun checkFixtures(source: com.nourtube.app.iptv.IptvSource, nowSeconds: Long) {
        val channels: List<IptvChannel> = (
            favoritesStore.favorites.first() + historyStore.channels.first()
            ).distinctBy { it.streamId }.take(MAX_CHANNELS_PER_RUN)
        if (channels.isEmpty()) return

        val found = channels.flatMap { channel ->
            val programs = runCatching { source.shortEpg(channel.streamId) }.getOrNull().orEmpty()
            matchAlertsFor(
                channelStreamId = channel.streamId,
                channelName = channel.name,
                categoryId = channel.categoryId.orEmpty(),
                programs = programs,
                nowUnixSeconds = nowSeconds,
            )
        }
        alertStore.claimUnnotifiedMatches(found, nowSeconds)
            .forEach { notifier.notifyMatch(it, nowSeconds) }
    }
}
