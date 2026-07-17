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
 * Persists movie/episode playback positions for "Continue Watching" (Nova redesign T4). One entry
 * per [IptvPlaybackPosition.key]; a save at ≥95% watched REMOVES the entry instead — a finished
 * item has nothing left to continue. Interface + InMemory default follows [IptvFavoritesStore].
 */
interface IptvPositionStore {
    /** Saved positions, most recently updated first. */
    val positions: Flow<List<IptvPlaybackPosition>>

    /** Upserts by key — or removes the key when the position is ≥95% of the duration. */
    suspend fun save(position: IptvPlaybackPosition)

    suspend fun remove(key: String)
    suspend fun clearAll()
}

/** Pure upsert/finished policy shared by both implementations. */
private fun List<IptvPlaybackPosition>.applying(position: IptvPlaybackPosition): List<IptvPlaybackPosition> {
    val without = filterNot { it.key == position.key }
    val finished = position.durationMs > 0 &&
        position.positionMs.toDouble() / position.durationMs.toDouble() >= 0.95
    return if (finished) without else without + position
}

private fun List<IptvPlaybackPosition>.newestFirst(): List<IptvPlaybackPosition> =
    sortedByDescending { it.updatedAt }

private val Context.iptvPositionsDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "iptv_positions")

/** DataStore-backed [IptvPositionStore]; the list is JSON in a single preference key. */
@Singleton
class DataStoreIptvPositionStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : IptvPositionStore {
    private val store = context.iptvPositionsDataStore

    override val positions: Flow<List<IptvPlaybackPosition>> = store.data.map { prefs ->
        (prefs[KEY_POSITIONS]?.let { parsePlaybackPositions(it) } ?: emptyList()).newestFirst()
    }

    override suspend fun save(position: IptvPlaybackPosition) {
        store.edit { prefs ->
            val current = prefs[KEY_POSITIONS]?.let { parsePlaybackPositions(it) } ?: emptyList()
            prefs[KEY_POSITIONS] = encodePlaybackPositions(current.applying(position))
        }
    }

    override suspend fun remove(key: String) {
        store.edit { prefs ->
            val current = prefs[KEY_POSITIONS]?.let { parsePlaybackPositions(it) } ?: emptyList()
            prefs[KEY_POSITIONS] = encodePlaybackPositions(current.filterNot { it.key == key })
        }
    }

    override suspend fun clearAll() {
        store.edit { it.remove(KEY_POSITIONS) }
    }

    private companion object {
        val KEY_POSITIONS = stringPreferencesKey("playback_positions_json")
    }
}

/** In-memory [IptvPositionStore] for ViewModel constructor defaults / tests (see [InMemoryIptvFavoritesStore]). */
class InMemoryIptvPositionStore : IptvPositionStore {
    private val state = MutableStateFlow<List<IptvPlaybackPosition>>(emptyList())
    override val positions: Flow<List<IptvPlaybackPosition>> = state.map { it.sortedByDescending { p -> p.updatedAt } }
    override suspend fun save(position: IptvPlaybackPosition) {
        state.value = state.value.applying(position)
    }
    override suspend fun remove(key: String) {
        state.value = state.value.filterNot { it.key == key }
    }
    override suspend fun clearAll() {
        state.value = emptyList()
    }
}
