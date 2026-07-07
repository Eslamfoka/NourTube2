package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** [SearchViewModel.results]' state: nothing searched yet, in flight, a result list, or an error message. */
sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data class Success(val videos: List<Video>) : SearchUiState
    data class Error(val message: String) : SearchUiState
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val contentSource: ContentSource,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _results = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val results: StateFlow<SearchUiState> = _results.asStateFlow()

    /** The in-flight [search] coroutine, if any -- cancelled when a newer search starts. */
    private var searchJob: Job? = null

    fun onQueryChange(newQuery: String) {
        _query.value = newQuery
    }

    /**
     * Runs [ContentSource.search] for the current [query], trimmed. A blank query resets state to
     * [SearchUiState.Idle] without calling the source -- there's nothing useful to search for, and
     * this avoids firing a network request every time the field is cleared.
     *
     * Any previous search still in flight is cancelled first, so a slow earlier request can never
     * overwrite the result of a newer one (last-completed-wins race).
     */
    fun search() {
        searchJob?.cancel()
        val trimmedQuery = _query.value.trim()
        if (trimmedQuery.isEmpty()) {
            _results.value = SearchUiState.Idle
            return
        }
        _results.value = SearchUiState.Loading
        searchJob = viewModelScope.launch {
            _results.value = when (val result = contentSource.search(trimmedQuery)) {
                is AppResult.Success -> SearchUiState.Success(result.value)
                is AppResult.Failure -> SearchUiState.Error(result.error.message)
            }
        }
    }
}
