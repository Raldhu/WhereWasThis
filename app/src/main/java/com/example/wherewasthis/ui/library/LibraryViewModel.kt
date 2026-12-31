package com.example.wherewasthis.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.wherewasthis.data.ApiClient
import com.example.wherewasthis.data.Media
import com.example.wherewasthis.data.ServerPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryState(
    val media: List<Media> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false, // pull-to-refresh in progress
    val error: String? = null, // the server can't be reached
    val actionError: String? = null, // an upload or delete failed
    val uploadProgress: Float? = null, // null = not uploading
)

class LibraryViewModel(private val api: ApiClient, val prefs: ServerPrefs) : ViewModel() {
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state

    init {
        // Poll fast while something is being transcribed, slowly otherwise.
        viewModelScope.launch {
            while (true) {
                refresh()
                delay(if (_state.value.media.any { it.isProcessing }) 2_000 else 10_000)
            }
        }
    }

    suspend fun refresh() {
        runCatching { api.listMedia() }
            .onSuccess { list -> _state.update { it.copy(media = list, loading = false, error = null) } }
            .onFailure { e -> _state.update { it.copy(loading = false, error = "Can't reach server: ${e.message}") } }
    }

    fun pullRefresh() {
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            refresh()
            _state.update { it.copy(refreshing = false) }
        }
    }

    fun upload(uri: Uri) {
        if (_state.value.uploadProgress != null) return
        viewModelScope.launch {
            _state.update { it.copy(uploadProgress = 0f, actionError = null) }
            runCatching { api.upload(uri) { p -> _state.update { s -> s.copy(uploadProgress = p) } } }
                .onFailure { e -> showActionError("Upload failed: ${e.message}") }
            _state.update { it.copy(uploadProgress = null) }
            refresh()
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            runCatching { api.delete(id) }
                .onFailure { e -> showActionError("Delete failed: ${e.message}") }
            refresh()
        }
    }

    /** Separate from [LibraryState.error], which every successful refresh clears. */
    private fun showActionError(message: String) {
        _state.update { it.copy(actionError = message) }
        viewModelScope.launch {
            delay(8_000)
            _state.update { if (it.actionError == message) it.copy(actionError = null) else it }
        }
    }

    fun setServer(url: String) {
        prefs.setBaseUrl(url)
        _state.update { it.copy(loading = true) }
        viewModelScope.launch { refresh() }
    }
}
