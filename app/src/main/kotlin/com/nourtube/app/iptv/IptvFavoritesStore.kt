package com.nourtube.app.iptv

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists the user's favorite live channels (Phase 6 slice). Stores the full lightweight channel
 * (id + name + icon) so the Favorites view renders across categories without re-fetching. Interface
 * so the ViewModel can be unit-tested with a fake.
 */
interface IptvFavoritesStore {
    /** The favorited channels, most-recently-added last. */
    val favorites: Flow<List<IptvChannel>>

    /** Adds [channel] if not already favorited, or removes it (matched by [IptvChannel.streamId]). */
    suspend fun toggle(channel: IptvChannel)
}

private val Context.iptvFavoritesDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "iptv_favorites")

/** DataStore-backed [IptvFavoritesStore]; the channel list is JSON in a single preference key. */
@Singleton
class DataStoreIptvFavoritesStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : IptvFavoritesStore {
    private val store = context.iptvFavoritesDataStore

    override val favorites: Flow<List<IptvChannel>> = store.data.map { prefs ->
        prefs[KEY_FAVORITES]?.let { parseXtreamLiveStreams(it) } ?: emptyList()
    }

    override suspend fun toggle(channel: IptvChannel) {
        store.edit { prefs ->
            val current = prefs[KEY_FAVORITES]?.let { parseXtreamLiveStreams(it) } ?: emptyList()
            val next = if (current.any { it.streamId == channel.streamId }) {
                current.filterNot { it.streamId == channel.streamId }
            } else {
                current + channel
            }
            prefs[KEY_FAVORITES] = encodeFavoriteChannels(next)
        }
    }

    private companion object {
        val KEY_FAVORITES = stringPreferencesKey("favorite_channels_json")
    }
}

/**
 * In-memory [IptvFavoritesStore] used as [IptvViewModel]'s constructor default, so the ViewModel's
 * existing unit tests need no favorites wiring. Hilt always injects the real
 * [DataStoreIptvFavoritesStore] in production (it supplies every constructor arg, ignoring defaults).
 */
class InMemoryIptvFavoritesStore : IptvFavoritesStore {
    private val state = MutableStateFlow<List<IptvChannel>>(emptyList())
    override val favorites: Flow<List<IptvChannel>> = state
    override suspend fun toggle(channel: IptvChannel) {
        state.value = if (state.value.any { it.streamId == channel.streamId }) {
            state.value.filterNot { it.streamId == channel.streamId }
        } else {
            state.value + channel
        }
    }
}
