package com.nourtube.app.whatsapp

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Drives the WhatsApp saver: which app and which folder is being browsed, whether access has been
 * granted for it, what's in it, and the outcome of a save.
 */
@HiltViewModel
class WhatsAppStatusViewModel @Inject constructor(
    private val repository: WhatsAppMediaRepository,
) : ViewModel() {

    private val _source = MutableStateFlow(WhatsAppSource.Standard)
    val source: StateFlow<WhatsAppSource> = _source.asStateFlow()

    private val _folderKind = MutableStateFlow(WhatsAppFolderKind.Statuses)
    val folderKind: StateFlow<WhatsAppFolderKind> = _folderKind.asStateFlow()

    private val _items = MutableStateFlow<List<WhatsAppMediaItem>>(emptyList())
    val items: StateFlow<List<WhatsAppMediaItem>> = _items.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /** False until the user grants the folder — the screen shows the explain-and-grant state. */
    private val _hasAccess = MutableStateFlow(false)
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    /** Ids currently being copied, so their tiles can show progress and ignore repeat taps. */
    private val _saving = MutableStateFlow<Set<Uri>>(emptySet())
    val saving: StateFlow<Set<Uri>> = _saving.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    /** One-shot user-facing result; the screen shows it and calls [messageShown]. */
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        refresh()
    }

    fun selectSource(source: WhatsAppSource) {
        if (_source.value == source) return
        _source.value = source
        refresh()
    }

    fun selectFolder(kind: WhatsAppFolderKind) {
        if (_folderKind.value == kind) return
        _folderKind.value = kind
        refresh()
    }

    /**
     * The folders the current selection reads. Statuses is one folder; chat media is two (video and
     * images), listed together and re-sorted by date so the grid reads as one timeline.
     */
    private fun currentFolders(): List<String> = when (_folderKind.value) {
        WhatsAppFolderKind.Statuses -> listOf(_source.value.statusesPath)
        WhatsAppFolderKind.ChatMedia -> _source.value.chatFolders
    }

    /** The folder the picker should open at — the first of the current selection. */
    fun folderToGrant(): String = currentFolders().first()

    fun pickerIntent(): Intent = repository.folderPickerIntent(folderToGrant())

    /** True once the app holds All-files access — then no folder picking is needed at all. */
    fun hasAllFilesAccess(): Boolean = repository.hasAllFilesAccess()

    /** The system settings screen for granting All-files access. */
    fun allFilesAccessIntent(): Intent = repository.allFilesAccessIntent()

    fun refresh() {
        viewModelScope.launch {
            _isLoading.value = true
            val folders = currentFolders()
            // Chat media spans two folders; access to either is enough to show something.
            _hasAccess.value = folders.any { repository.hasAccessTo(it) }
            _items.value = if (_hasAccess.value) {
                folders.flatMap { repository.listMedia(it) }.sortedByDescending { it.lastModifiedMillis }
            } else {
                emptyList()
            }
            _isLoading.value = false
        }
    }

    /** The user came back from the system folder picker. */
    fun onFolderPicked(treeUri: Uri?) {
        if (treeUri == null) return
        viewModelScope.launch {
            val granted = repository.rememberGrant(treeUri)
            if (granted == null) {
                _message.value = "That folder can't be read. Pick the folder inside internal storage."
                return@launch
            }
            val wanted = folderToGrant()
            if (!grantCovers(granted, wanted)) {
                // Better to say which folder is needed than to show an empty grid and let the user
                // conclude they have no statuses.
                _message.value = "Granted $granted, but this needs $wanted (or a folder above it)."
            }
            refresh()
        }
    }

    fun save(item: WhatsAppMediaItem) {
        if (item.uri in _saving.value) return
        viewModelScope.launch {
            _saving.value = _saving.value + item.uri
            _message.value = when (val outcome = repository.save(item)) {
                is SaveOutcome.Saved -> "Saved to your gallery"
                is SaveOutcome.Failed -> outcome.reason
            }
            _saving.value = _saving.value - item.uri
        }
    }

    /** Save everything currently listed, reporting one summary rather than a toast per file. */
    fun saveAll() {
        val toSave = _items.value
        if (toSave.isEmpty()) return
        viewModelScope.launch {
            _saving.value = _saving.value + toSave.map { it.uri }
            var saved = 0
            var failed = 0
            toSave.forEach { item ->
                when (repository.save(item)) {
                    is SaveOutcome.Saved -> saved++
                    is SaveOutcome.Failed -> failed++
                }
                _saving.value = _saving.value - item.uri
            }
            _message.value = buildString {
                append("Saved $saved to your gallery")
                if (failed > 0) append(" · $failed couldn't be saved")
            }
        }
    }

    fun messageShown() {
        _message.value = null
    }
}
