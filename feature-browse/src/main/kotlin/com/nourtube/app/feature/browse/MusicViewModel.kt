package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.HiddenContentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Music tab's view model: a single section fed by [ContentSource.fetchMusic] -- the music
 * trending kiosk. Deliberately the same shape as [BrowseViewModel] minus the "From your
 * subscriptions" section (there is no music-specific subscriptions concept), so it shares the
 * same conventions: a plain nullable [errorMessage] (no dedicated loading state) that is only set
 * when [ContentSource.fetchMusic] fails outright, and a final hidden-content filter -- by
 * [Video.id] via [HiddenContentRepository.hiddenVideoIds] or by [Video.channelId] via
 * [HiddenContentRepository.hiddenChannelIds] -- applied over the already-fetched list.
 */
@HiltViewModel
class MusicViewModel @Inject constructor(
    private val contentSource: ContentSource,
    private val hiddenContentRepository: HiddenContentRepository,
) : ViewModel() {

    private val _musicVideos = MutableStateFlow<List<Video>>(emptyList())
    val musicVideos: StateFlow<List<Video>> = _musicVideos.asStateFlow()

    /**
     * Set to a user-facing message when [ContentSource.fetchMusic] fails outright (no internet,
     * YouTube extraction breaking, rate-limiting, etc.), `null` otherwise.
     */
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /**
     * True from the moment [refresh] is called (a pull-to-refresh gesture on [MusicScreen]) until
     * the re-fetch it triggers lands. Never true for the automatic initial load, only for an
     * explicit [refresh] call -- same shape as `BrowseViewModel.isRefreshing`.
     */
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /**
     * Bumped by [refresh] to force [musicResultFlow] to re-fetch. Also serves as the initial-load
     * trigger (its starting value 0), replacing the previous single-shot `flow { emit(...) }`
     * wrapper -- same shape as `BrowseViewModel.refreshSignal`.
     */
    private val refreshSignal = MutableStateFlow(0)

    init {
        val musicResultFlow = refreshSignal.map { contentSource.fetchMusic() }

        viewModelScope.launch {
            combine(
                musicResultFlow,
                hiddenContentRepository.hiddenVideoIds,
                hiddenContentRepository.hiddenChannelIds,
            ) { musicResult, hiddenVideoIds, hiddenChannelIds ->
                fun isVisible(video: Video) =
                    video.id !in hiddenVideoIds && (video.channelId == null || video.channelId !in hiddenChannelIds)

                when (musicResult) {
                    is AppResult.Success -> {
                        _musicVideos.value = musicResult.value.filter(::isVisible)
                        _errorMessage.value = null
                    }
                    is AppResult.Failure -> {
                        _musicVideos.value = emptyList()
                        _errorMessage.value = musicResult.error.message
                    }
                }
                _isRefreshing.value = false
            }.collect {}
        }
    }

    /** Pull-to-refresh: re-fetches the feed from scratch. See [refreshSignal]'s doc. */
    fun refresh() {
        _isRefreshing.value = true
        refreshSignal.value += 1
    }
}
