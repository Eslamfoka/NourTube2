package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_SUBSCRIPTIONS = stringPreferencesKey("subscriptions_json")

@Serializable
internal data class StoredSubscribedChannel(
    val channelId: String,
    val name: String,
    val avatarUrl: String,
    val subscribedAtMillis: Long,
)

internal fun StoredSubscribedChannel.toSubscribedChannel(): SubscribedChannel =
    SubscribedChannel(channelId, name, avatarUrl, subscribedAtMillis)

internal fun SubscribedChannel.toStoredSubscribedChannel(): StoredSubscribedChannel =
    StoredSubscribedChannel(channelId, name, avatarUrl, subscribedAtMillis)

/** Corrupt/unparseable JSON must never crash the app -- it decodes to an empty list instead. */
internal fun decodeSubscriptions(raw: String?): List<StoredSubscribedChannel> {
    if (raw == null) return emptyList()
    return try {
        libraryJson.decodeFromString<List<StoredSubscribedChannel>>(raw)
    } catch (e: Exception) {
        emptyList()
    }
}

@Singleton
class SubscriptionsRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : SubscriptionsRepository {

    override val subscriptions: Flow<List<SubscribedChannel>> = dataStore.data.map { prefs ->
        decodeSubscriptions(prefs[KEY_SUBSCRIPTIONS])
            .map { it.toSubscribedChannel() }
            .sortedByDescending { it.subscribedAtMillis }
    }

    override suspend fun subscribe(channel: SubscribedChannel) {
        dataStore.edit { prefs ->
            val withoutExisting = decodeSubscriptions(prefs[KEY_SUBSCRIPTIONS])
                .filterNot { it.channelId == channel.channelId }
            val updated = listOf(channel.toStoredSubscribedChannel()) + withoutExisting
            prefs[KEY_SUBSCRIPTIONS] = libraryJson.encodeToString(updated)
        }
    }

    override suspend fun unsubscribe(channelId: String) {
        dataStore.edit { prefs ->
            val updated = decodeSubscriptions(prefs[KEY_SUBSCRIPTIONS]).filterNot { it.channelId == channelId }
            prefs[KEY_SUBSCRIPTIONS] = libraryJson.encodeToString(updated)
        }
    }

    override fun isSubscribed(channelId: String): Flow<Boolean> = dataStore.data.map { prefs ->
        decodeSubscriptions(prefs[KEY_SUBSCRIPTIONS]).any { it.channelId == channelId }
    }
}
