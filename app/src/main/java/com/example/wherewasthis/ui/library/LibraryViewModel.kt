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
    val error: String? = null,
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
            _state.update { it.copy(uploadProgress = 0f, error = null) }
            runCatching { api.upload(uri) { p -> _state.update { s -> s.copy(uploadProgress = p) } } }
                .onFailure { e -> _state.update { it.copy(error = "Upload failed: ${e.message}") } }
            _state.update { it.copy(uploadProgress = null) }
            refresh()
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            runCatching { api.delete(id) }
                .onFailure { e -> _state.update { it.copy(error = "Delete failed: ${e.message}") } }
            refresh()
        }
    }

    fun setServer(url: String) {
        prefs.setBaseUrl(url)
        _state.update { it.copy(loading = true) }
        viewModelScope.launch { refresh() }
    }
}
