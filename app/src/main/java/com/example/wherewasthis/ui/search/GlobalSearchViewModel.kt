package com.example.wherewasthis.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.wherewasthis.data.ApiClient
import com.example.wherewasthis.data.Hit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GlobalSearchState(
    val query: String = "",
    val submitted: String = "", // the query the results belong to (for highlighting)
    val results: List<Hit> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
) {
    /** Results grouped by recording, keeping the best-ranked recording first. */
    val grouped: List<Pair<String, List<Hit>>>
        get() = results.groupBy { it.mediaId }.values.map { hits -> hits.first().title to hits }
}

class GlobalSearchViewModel(private val api: ApiClient) : ViewModel() {
    private val _state = MutableStateFlow(GlobalSearchState())
    val state: StateFlow<GlobalSearchState> = _state
    private var job: Job? = null

    fun onQueryChange(q: String) = _state.update { it.copy(query = q) }

    fun search() {
        val q = _state.value.query.trim()
        if (q.isEmpty()) return
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            runCatching { api.search(q, mediaId = null, k = 15) }
                .onSuccess { r -> _state.update { it.copy(results = r, submitted = q, loading = false) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.message ?: "Search failed") } }
        }
    }
}
