package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val contentSource: ContentSource,
) : ViewModel() {

    private val _videos = MutableStateFlow<List<Video>>(emptyList())
    val videos: StateFlow<List<Video>> = _videos.asStateFlow()

    /**
     * Set to a user-facing message when [ContentSource.fetchHome] fails (no internet, YouTube
     * extraction breaking, rate-limiting, etc. -- all real, expected failure modes now that this
     * is backed by a real extractor instead of fake data that never failed), `null` otherwise.
     * This screen has no Snackbar/event channel like `:player`'s, so a plain nullable message
     * field the Composable renders directly is the simplest option consistent with its size.
     */
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    init {
        viewModelScope.launch {
            when (val result = contentSource.fetchHome()) {
                is AppResult.Success -> {
                    _videos.value = result.value
                    _errorMessage.value = null
                }
                is AppResult.Failure -> {
                    _videos.value = emptyList()
                    _errorMessage.value = result.error.message
                }
            }
        }
    }
}
