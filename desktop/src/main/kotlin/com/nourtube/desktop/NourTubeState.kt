package com.nourtube.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * App-wide state held once at the top and shared by every screen: the IPTV session, what's playing,
 * and favourites. Kept here (rather than inside a screen) so a favourite tapped in Library plays in
 * Live TV, and so sign-in survives across tabs. Changes persist through [AppStore].
 *
 * Not a formal ViewModel — the desktop build has no Hilt — but the same idea: state + the operations
 * that mutate it, with Compose-observable backing fields.
 */
class NourTubeState {
    // The shared build always uses the bundled Nour TV account. The personal build uses a saved login
    // if there is one, otherwise the bundled account too — so IPTV is signed in out of the box.
    var credentials: IptvCredentials? by mutableStateOf(
        if (BuildFlavor.isShared) bundledCredentials() else (AppStore.load().credentials() ?: bundledCredentials()),
    )
        private set
    var currentUrl by mutableStateOf<String?>(null)
        private set
    var currentTitle by mutableStateOf("")
        private set

    val favorites = mutableStateListOf<FavoriteChannel>().apply { addAll(AppStore.load().favorites) }

    fun onLoggedIn(c: IptvCredentials) {
        credentials = c
        persist()
    }

    fun logout() {
        credentials = null
        currentUrl = null
        currentTitle = ""
        persist()
    }

    /** Play [streamId] using the signed-in account. No-op if not signed in. */
    fun play(streamId: String, title: String) {
        val c = credentials ?: return
        currentUrl = XtreamClient.streamUrl(c, streamId)
        currentTitle = title
    }

    fun isFavorite(streamId: String): Boolean = favorites.any { it.streamId == streamId }

    fun toggleFavorite(streamId: String, name: String) {
        val i = favorites.indexOfFirst { it.streamId == streamId }
        if (i >= 0) favorites.removeAt(i) else favorites.add(FavoriteChannel(streamId, name))
        persist()
    }

    /** The current login + favourites as a persistable/exportable snapshot. */
    fun currentPersisted(): PersistedState {
        val c = credentials
        return PersistedState(c?.serverUrl, c?.username, c?.password, favorites.toList())
    }

    /** Replace the session + favourites from an imported subscription file. */
    fun importSubscription(imported: PersistedState) {
        credentials = if (BuildFlavor.isShared) bundledCredentials() else (imported.credentials() ?: bundledCredentials())
        favorites.clear()
        favorites.addAll(imported.favorites)
        currentUrl = null
        currentTitle = ""
        persist()
    }

    private fun persist() {
        AppStore.save(currentPersisted())
    }
}
