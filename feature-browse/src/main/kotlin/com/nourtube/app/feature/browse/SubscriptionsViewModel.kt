package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.DispatcherProvider
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.InputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Result of a completed Takeout/NewPipe subscriptions import -- see [SubscriptionsViewModel.importFromTakeout]. */
sealed class SubscriptionsImportResult {
    /** [newCount] excludes rows whose channel was already subscribed (repository `subscribe` is idempotent by id). */
    data class Imported(val newCount: Int) : SubscriptionsImportResult()

    /** The file couldn't be opened, or [TakeoutSubscriptionsParser] found no usable rows in it. */
    data object NoneFound : SubscriptionsImportResult()
}

/**
 * Subscriptions tab's view model: the subscribed-channel list (feeding the top avatar row) plus
 * the combined "latest uploads across all subscriptions" feed below it (see
 * [fetchCombinedSubscriptionsFeed]'s KDoc for the assembly rules -- every subscription is fetched,
 * unlike [BrowseViewModel]'s Home-feed section which only considers the 5 newest).
 *
 * Both are re-derived every time [SubscriptionsRepository.subscriptions] changes (subscribing to
 * or unsubscribing from a channel), not just once on init. Each fetch also records its newest
 * upload timestamp into [subscriptionsFeedCache], one of the three feed assemblies feeding the
 * app-level `InboxViewModel`'s bell-dot decision.
 *
 * No hidden-content filtering here: unlike Home/Music (general-purpose discovery feeds where a
 * user might want to silence a specific disliked video/channel), Subscriptions is an explicit,
 * curated list the user already opted into -- Task 8's brief doesn't call for it, and Tasks 6/7's
 * hidden-content feature is scoped to the browse/discovery surfaces.
 */
@HiltViewModel
class SubscriptionsViewModel @Inject constructor(
    private val contentSource: ContentSource,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val subscriptionsFeedCache: SubscriptionsFeedCache,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModel() {

    private val _channels = MutableStateFlow<List<SubscribedChannel>>(emptyList())
    val channels: StateFlow<List<SubscribedChannel>> = _channels.asStateFlow()

    private val _feedVideos = MutableStateFlow<List<Video>>(emptyList())
    val feedVideos: StateFlow<List<Video>> = _feedVideos.asStateFlow()

    private val _importResult = MutableStateFlow<SubscriptionsImportResult?>(null)

    /** Latest completed import's outcome, for [SubscriptionsScreen] to surface as a snackbar; cleared by [importResultShown]. */
    val importResult: StateFlow<SubscriptionsImportResult?> = _importResult.asStateFlow()

    private val _isImporting = MutableStateFlow(false)

    /**
     * Whether [importFromTakeout] is currently running -- lets [SubscriptionsScreen] disable its
     * "Import" button while true, mirroring how `PlayerDownloadBridge.isDownloadingFullVideo` /
     * `PlayerViewModel.isExportingClip` guard their own buttons. Without this, a second tap while
     * a large import is still reading/parsing/writing would race the first: both would
     * independently snapshot [SubscriptionsRepository.subscriptions] and write their own
     * [importResult], and `StateFlow` conflation means one of the two snackbar messages could be
     * silently dropped.
     */
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)

    /** True during a pull-to-refresh re-fetch (Round 9) -- drives [SubscriptionsScreen]'s spinner. */
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /** Bumped by [refresh] to re-fetch the feed even when the subscription list itself hasn't changed. */
    private val refreshSignal = MutableStateFlow(0)

    init {
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                subscriptionsRepository.subscriptions,
                refreshSignal,
            ) { subscriptions, _ -> subscriptions }.collect { subscriptions ->
                _channels.value = subscriptions
                val feed = fetchCombinedSubscriptionsFeed(contentSource, subscriptions)
                _feedVideos.value = feed
                subscriptionsFeedCache.recordFeed(feed)
                _isRefreshing.value = false
            }
        }
    }

    /** Pull-to-refresh: re-fetches the combined subscriptions feed. */
    fun refresh() {
        _isRefreshing.value = true
        refreshSignal.value += 1
    }

    /**
     * Reads [openStream]'s bytes as UTF-8 text, parses it with [TakeoutSubscriptionsParser] (Google
     * Takeout CSV or a NewPipe subscriptions.json export), then bulk-subscribes every parsed channel
     * through a single [SubscriptionsRepository.subscribeAll] call -- whose batch is idempotent by
     * `channelId`, so re-importing the same file (or one that overlaps existing subscriptions) is
     * always safe. A single batch call (rather than one `subscribe` call per row) matters at scale: a
     * Takeout export can carry hundreds/thousands of rows, and [subscriptionsRepository]'s
     * `subscriptions` Flow is reactively collected in [init] to refresh the combined feed -- one
     * `subscribe` call per row would mean one full network re-fetch of every subscribed channel per
     * row, an O(n^2) cascade for a bulk import.
     *
     * [openStream] -- rather than a `Uri`/`ContentResolver` -- is the seam that keeps this testable
     * without an Android `Context`: [SubscriptionsScreen] hoists the SAF file-picker launcher and
     * hands this a lambda that opens the picked `Uri` via `contentResolver.openInputStream`. Reading
     * and parsing both run on [dispatcherProvider]'s `io` dispatcher -- `openStream()` can itself
     * block (some SAF document providers proxy over the network) and a multi-hundred-KB CSV read +
     * parse is real off-Main work, matching how every other I/O-bound call site in this codebase
     * (`NewPipeContentSource`, `ScreenshotSaver`, `ClipExporter`) avoids doing this on Main.
     *
     * The subscribed-at timestamp for row *N* (0-indexed) is `nowMillis - N`, so the file's row order
     * is preserved in the subscriptions list (which sorts newest-subscribed-first) -- the file itself
     * has no per-row date to use instead. [SubscribedChannel.avatarUrl] is left blank: neither export
     * format carries an avatar image, and [SubscriptionsScreen]'s `AsyncImage` simply renders nothing
     * for a blank URL until the user visits that channel and it's re-subscribed with a real one via
     * another path (e.g. [com.nourtube.app.VideoActionsViewModel]'s "Subscribe" video option).
     *
     * Sets [importResult] to [SubscriptionsImportResult.NoneFound] if the stream can't be opened or
     * the parser finds no usable rows, or [SubscriptionsImportResult.Imported] with the count of
     * rows whose channel wasn't already subscribed (duplicates -- both against existing subscriptions
     * and repeated within the file itself -- are subscribed idempotently but not counted twice).
     *
     * A no-op while [isImporting] is already true: guards against a second picker invocation (or
     * rapid repeat tap) racing an import still in flight, the same way
     * `PlayerViewModel.downloadSegment` guards on `isExportingClip`.
     */
    fun importFromTakeout(nowMillis: Long = System.currentTimeMillis(), openStream: () -> InputStream?) {
        if (_isImporting.value) return
        _isImporting.value = true

        viewModelScope.launch {
            try {
                val parsed = withContext(dispatcherProvider.io) {
                    val text = runCatching { openStream()?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
                    text?.let(TakeoutSubscriptionsParser::parse).orEmpty()
                }
                if (parsed.isEmpty()) {
                    _importResult.value = SubscriptionsImportResult.NoneFound
                    return@launch
                }

                val seenChannelIds = subscriptionsRepository.subscriptions.first().map { it.channelId }.toMutableSet()
                var newCount = 0
                val channels = parsed.mapIndexed { index, subscription ->
                    if (seenChannelIds.add(subscription.channelId)) newCount++
                    SubscribedChannel(
                        channelId = subscription.channelId,
                        name = subscription.name,
                        avatarUrl = "",
                        subscribedAtMillis = nowMillis - index,
                    )
                }
                subscriptionsRepository.subscribeAll(channels)
                _importResult.value = SubscriptionsImportResult.Imported(newCount)
            } finally {
                _isImporting.value = false
            }
        }
    }

    /** Clears [importResult] once [SubscriptionsScreen] has shown its snackbar, so rotation/re-collection doesn't repeat it. */
    fun importResultShown() {
        _importResult.value = null
    }

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _exportResult = MutableStateFlow<SubscriptionsExportResult?>(null)
    val exportResult: StateFlow<SubscriptionsExportResult?> = _exportResult.asStateFlow()

    /** Default filename the save dialog is pre-filled with. */
    fun exportFileName(nowMillis: Long = System.currentTimeMillis()): String =
        subscriptionsExportFileName(nowMillis)

    /**
     * Writes the current subscriptions to [openStream] as a NewPipe-shaped `subscriptions.json`
     * ([encodeSubscriptionsExport]).
     *
     * Takes an `openStream` lambda rather than a `Uri`/`ContentResolver` for the same reason
     * [importFromTakeout] does: it's the seam that keeps this testable without Android, with
     * [SubscriptionsScreen] supplying `contentResolver.openOutputStream` on the picked Uri.
     *
     * Exporting an empty list is reported as [SubscriptionsExportResult.NothingToExport] rather
     * than silently writing an empty file the owner would later wonder about.
     *
     * A no-op while an export is already running, matching [importFromTakeout]'s guard.
     */
    fun exportSubscriptions(openStream: () -> java.io.OutputStream?) {
        if (_isExporting.value) return
        _isExporting.value = true

        viewModelScope.launch {
            try {
                val channels = subscriptionsRepository.subscriptions.first()
                if (channels.isEmpty()) {
                    _exportResult.value = SubscriptionsExportResult.NothingToExport
                    return@launch
                }
                val wrote = withContext(dispatcherProvider.io) {
                    runCatching {
                        val payload = encodeSubscriptionsExport(channels).toByteArray(Charsets.UTF_8)
                        openStream()?.use { it.write(payload) } ?: error("no output stream")
                    }.isSuccess
                }
                _exportResult.value = if (wrote) {
                    SubscriptionsExportResult.Exported(channels.size)
                } else {
                    SubscriptionsExportResult.Failed
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    /** Clears [exportResult] once the screen has shown its snackbar. */
    fun exportResultShown() {
        _exportResult.value = null
    }
}

/** Outcome of an export, for the screen's snackbar. */
sealed interface SubscriptionsExportResult {
    data class Exported(val count: Int) : SubscriptionsExportResult
    data object NothingToExport : SubscriptionsExportResult
    data object Failed : SubscriptionsExportResult
}
