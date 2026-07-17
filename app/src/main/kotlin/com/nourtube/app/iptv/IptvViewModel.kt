package com.nourtube.app.iptv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The channel-list UI state for the currently selected category. */
sealed interface IptvListState {
    data object Loading : IptvListState
    data class Content(val channels: List<IptvChannel>) : IptvListState
    data object Empty : IptvListState
    data class Error(val message: String) : IptvListState
}

/**
 * Backs the Live TV tab (Phase 1). Owns the Xtream login flow, the persisted [IptvCredentials], and
 * the live category/channel listings. A selected channel is played by navigating to the dedicated
 * libVLC player route (the UI passes the channel's streamId + name); this ViewModel no longer routes
 * playback through the ExoPlayer path.
 */
@HiltViewModel
class IptvViewModel @Inject constructor(
    private val sourceFactory: IptvSourceFactory,
    private val credentialStore: IptvCredentialStore,
) : ViewModel() {

    val credentials: StateFlow<IptvCredentials?> =
        credentialStore.credentials.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _isLoggingIn = MutableStateFlow(false)
    val isLoggingIn: StateFlow<Boolean> = _isLoggingIn.asStateFlow()

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError: StateFlow<String?> = _loginError.asStateFlow()

    private val _categories = MutableStateFlow<List<IptvCategory>>(emptyList())
    val categories: StateFlow<List<IptvCategory>> = _categories.asStateFlow()

    private val _selectedCategoryId = MutableStateFlow<String?>(null)
    val selectedCategoryId: StateFlow<String?> = _selectedCategoryId.asStateFlow()

    private val _channelState = MutableStateFlow<IptvListState>(IptvListState.Loading)
    val channelState: StateFlow<IptvListState> = _channelState.asStateFlow()

    private var channelLoadJob: Job? = null

    init {
        // Load categories once whenever we become logged in (launch with saved creds, or right after
        // a successful login persists them). The collect is itself the subscriber that starts the
        // WhileSubscribed credentials flow.
        viewModelScope.launch {
            credentials.collect { creds ->
                if (creds != null && _categories.value.isEmpty()) loadCategories(creds)
            }
        }
    }

    fun login(server: String, username: String, password: String) {
        if (_isLoggingIn.value) return
        val normalizedServer = normalizeIptvServerUrl(server)
        if (normalizedServer.isBlank() || username.isBlank() || password.isBlank()) {
            _loginError.value = "Enter your server URL, username and password."
            return
        }
        val creds = IptvCredentials(normalizedServer, username.trim(), password)
        viewModelScope.launch {
            _isLoggingIn.value = true
            _loginError.value = null
            val ok = runCatching { sourceFactory.create(creds).login() }.getOrDefault(false)
            if (ok) credentialStore.save(creds) // credentials flow re-emits; init loads categories
            else _loginError.value = "Login failed — check the server URL, username and password."
            _isLoggingIn.value = false
        }
    }

    fun logout() {
        viewModelScope.launch {
            channelLoadJob?.cancel()
            credentialStore.clear()
            _categories.value = emptyList()
            _channelState.value = IptvListState.Loading
            _selectedCategoryId.value = null
            _loginError.value = null
        }
    }

    /** Load the channels for [categoryId] (null = all live channels). */
    fun selectCategory(categoryId: String?) {
        _selectedCategoryId.value = categoryId
        val creds = credentials.value ?: return
        loadChannels(creds, categoryId)
    }

    /** Re-run the current category's channel load (from the Error state's retry affordance). */
    fun retryChannels() {
        val creds = credentials.value ?: return
        loadChannels(creds, _selectedCategoryId.value)
    }

    private fun loadChannels(creds: IptvCredentials, categoryId: String?) {
        channelLoadJob?.cancel()
        channelLoadJob = viewModelScope.launch {
            _channelState.value = IptvListState.Loading
            _channelState.value = runCatching { sourceFactory.create(creds).liveStreams(categoryId) }.fold(
                onSuccess = { if (it.isEmpty()) IptvListState.Empty else IptvListState.Content(it) },
                onFailure = { IptvListState.Error("Couldn't load channels. Tap to retry.") },
            )
        }
    }

    private fun loadCategories(creds: IptvCredentials) {
        viewModelScope.launch {
            val cats = runCatching { sourceFactory.create(creds).liveCategories() }.getOrDefault(emptyList())
            _categories.value = cats
            selectCategory(cats.firstOrNull()?.id) // null → all channels if the portal has no categories
        }
    }
}
