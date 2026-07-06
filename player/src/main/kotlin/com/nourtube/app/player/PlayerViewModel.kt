package com.nourtube.app.player

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Feature
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.vip.api.FeatureGate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val NAV_ARG_VIDEO_ID = "videoId"

@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val streamResolver: StreamResolver,
    val playerConnection: PlayerConnection,
    featureGate: FeatureGate,
) : ViewModel() {

    private val videoId: String = checkNotNull(savedStateHandle[NAV_ARG_VIDEO_ID]) {
        "PlayerViewModel requires a '$NAV_ARG_VIDEO_ID' navigation argument"
    }

    private val _uiState = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    /** Whether the user has unlocked background playback — exposed for a future UI affordance. */
    val isBackgroundPlaybackUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.BACKGROUND_PLAYBACK)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.BACKGROUND_PLAYBACK))

    init {
        viewModelScope.launch {
            playerConnection.connect()
            when (val result = streamResolver.resolveStream(videoId)) {
                is AppResult.Success -> {
                    playerConnection.playStream(result.value.streamUrl, videoId)
                    _uiState.value = PlayerUiState.Ready
                }
                is AppResult.Failure -> {
                    _uiState.value = PlayerUiState.Error(result.error.message)
                }
            }
        }
    }
}
