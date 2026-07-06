package com.nourtube.app.startup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private val KEY_HAS_BEEN_SHOWN = booleanPreferencesKey("has_been_shown")

@HiltViewModel
class StartupMessageViewModel @Inject constructor(
    @StartupPrefsDataStore private val dataStore: DataStore<Preferences>,
    private val policy: StartupMessagePolicy,
) : ViewModel() {

    val shouldShow: StateFlow<Boolean> = dataStore.data
        .map { prefs -> policy == StartupMessagePolicy.ALWAYS || prefs[KEY_HAS_BEEN_SHOWN] != true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun dismiss() {
        viewModelScope.launch {
            dataStore.edit { prefs -> prefs[KEY_HAS_BEEN_SHOWN] = true }
        }
    }
}
