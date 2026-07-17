package com.nourtube.app.iptv

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Persists the IPTV portal credentials. Interface so ViewModels can be unit-tested with a fake. */
interface IptvCredentialStore {
    /** The saved credentials, or `null` when none are stored (or the server/username is blank). */
    val credentials: Flow<IptvCredentials?>
    suspend fun save(credentials: IptvCredentials)
    suspend fun clear()
}

private val Context.iptvDataStore: DataStore<Preferences> by preferencesDataStore(name = "iptv_credentials")

/** DataStore-backed [IptvCredentialStore] — readable only by NourTube (Android per-app sandbox). */
@Singleton
class DataStoreIptvCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : IptvCredentialStore {
    private val store = context.iptvDataStore

    override val credentials: Flow<IptvCredentials?> = store.data.map { prefs ->
        val server = prefs[KEY_SERVER]
        val username = prefs[KEY_USERNAME]
        val password = prefs[KEY_PASSWORD]
        if (server.isNullOrBlank() || username.isNullOrBlank()) null
        else IptvCredentials(server, username, password ?: "")
    }

    override suspend fun save(credentials: IptvCredentials) {
        store.edit { prefs ->
            prefs[KEY_SERVER] = credentials.serverUrl
            prefs[KEY_USERNAME] = credentials.username
            prefs[KEY_PASSWORD] = credentials.password
        }
    }

    override suspend fun clear() {
        store.edit { it.clear() }
    }

    private companion object {
        val KEY_SERVER = stringPreferencesKey("server_url")
        val KEY_USERNAME = stringPreferencesKey("username")
        val KEY_PASSWORD = stringPreferencesKey("password")
    }
}
