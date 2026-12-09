package com.example.wherewasthis.ui.player

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.wherewasthis.data.ApiClient
import com.example.wherewasthis.data.AskEvent
import com.example.wherewasthis.data.Hit
import com.example.wherewasthis.data.Segment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One question and its (possibly still streaming) answer. */
data class Turn(
    val question: String,
    val answer: String = "",
    val sources: List<Hit> = emptyList(),
    val cited: List<Int> = emptyList(), // 1-based indices into sources
    val streaming: Boolean = true,
    val error: String? = null,
    val status: String? = null, // progress note from the server, e.g. "Reading the whole recording…"
)

data class AskState(
    val input: String = "",
    val turns: List<Turn> = emptyList(),
) {
    val streaming get() = turns.lastOrNull()?.streaming == true
}

data class SearchState(
    val query: String = "",
    val submitted: String = "",
    val results: List<Hit> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

data class PlayerState(
    val title: String = "",
    val durationMs: Long? = null,
    val transcript: List<Segment> = emptyList(),
    val transcriptLoaded: Boolean = false,
    val positionMs: Long = 0,
    val isPlaying: Boolean = false,
    val ask: AskState = AskState(),
    val search: SearchState = SearchState(),
)

/**
 * Owns the ExoPlayer so playback survives rotation (the ViewModel outlives the Activity recreation).
 * Uses the Application context only, so the Activity is never leaked.
 */
class PlayerViewModel(
    app: Application,
    private val api: ApiClient,
    private val mediaId: Long,
    startMs: Long = 0,
) : ViewModel() {

    val player: ExoPlayer = ExoPlayer.Builder(app).build().apply {
        // The backend serves HTTP Range requests, so seeking doesn't download what's skipped.
        setMediaItem(MediaItem.fromUri(api.mediaFileUrl(mediaId)), startMs)
        playWhenReady = startMs > 0 // opened from a search result: start playing at that moment
        prepare()
    }

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state
    private var askJob: Job? = null

    init {
        viewModelScope.launch {
            runCatching { api.getMedia(mediaId) }
                .onSuccess { m -> _state.update { it.copy(title = m.title, durationMs = m.durationMs) } }
        }
        viewModelScope.launch {
            val t = runCatching { api.transcript(mediaId) }.getOrDefault(emptyList())
            _state.update { it.copy(transcript = t, transcriptLoaded = true) }
        }
        // Track playback position for the synced transcript (Player has no position callback).
        viewModelScope.launch {
            while (isActive) {
                if (player.playbackState != Player.STATE_IDLE) {
                    _state.update { it.copy(positionMs = player.currentPosition, isPlaying = player.isPlaying) }
                }
                delay(250)
            }
        }
    }

    fun seekTo(ms: Long) {
        player.seekTo(ms)
        player.play()
    }

    // ---- Ask (RAG answer, streamed, kept as a conversation) ----

    fun onInputChange(q: String) = _state.update { it.copy(ask = it.ask.copy(input = q)) }

    fun ask(question: String = _state.value.ask.input) {
        val q = question.trim()
        if (q.isEmpty() || _state.value.ask.streaming) return
        _state.update { it.copy(ask = AskState(input = "", turns = it.ask.turns + Turn(q))) }
        askJob = viewModelScope.launch {
            try {
                api.ask(q, mediaId).collect { ev -> updateLastTurn { reduce(it, ev) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateLastTurn { it.copy(error = e.message ?: "Request failed") }
            } finally {
                updateLastTurn { it.copy(streaming = false) }
            }
        }
    }

    /** Stop generating: cancelling the Flow also cancels the HTTP request. */
    fun stop() {
        askJob?.cancel()
    }

    fun clearConversation() {
        askJob?.cancel()
        _state.update { it.copy(ask = AskState()) }
    }

    private fun updateLastTurn(f: (Turn) -> Turn) = _state.update { s ->
        val turns = s.ask.turns
        if (turns.isEmpty()) s else s.copy(ask = s.ask.copy(turns = turns.dropLast(1) + f(turns.last())))
    }

    // ---- Search (raw retrieval results) ----

    fun onQueryChange(q: String) = _state.update { it.copy(search = it.search.copy(query = q)) }

    fun search() {
        val q = _state.value.search.query.trim()
        if (q.isEmpty()) return
        _state.update { it.copy(search = it.search.copy(loading = true, error = null)) }
        viewModelScope.launch {
            runCatching { api.search(q, mediaId) }
                .onSuccess { r -> _state.update { it.copy(search = it.search.copy(results = r, submitted = q, loading = false)) } }
                .onFailure { e -> _state.update { it.copy(search = it.search.copy(loading = false, error = e.message)) } }
        }
    }

    override fun onCleared() {
        player.release()
    }

    companion object {
        /** Pure state reducer for SSE events: easy to unit test. */
        fun reduce(t: Turn, ev: AskEvent): Turn = when (ev) {
            is AskEvent.Status -> t.copy(status = ev.message)
            is AskEvent.Sources -> t.copy(sources = ev.hits, status = null)
            is AskEvent.Token -> t.copy(answer = t.answer + ev.text)
            is AskEvent.Done -> t.copy(answer = ev.answer, cited = ev.cited, streaming = false)
            is AskEvent.Error -> t.copy(error = ev.message, streaming = false)
        }
    }
}
