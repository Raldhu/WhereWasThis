package com.example.wherewasthis.ui.search

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.wherewasthis.data.Hit
import com.example.wherewasthis.ui.common.EmptyState
import com.example.wherewasthis.ui.common.MediaThumb
import com.example.wherewasthis.ui.common.PillTextField
import com.example.wherewasthis.ui.common.TimestampPill
import com.example.wherewasthis.ui.common.highlight

private val EXAMPLES = listOf("pricing", "the main conclusion", "a book recommendation")

@Composable
fun GlobalSearchScreen(vm: GlobalSearchViewModel, onBack: () -> Unit, onOpenAt: (Hit) -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Scaffold { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                PillTextField(
                    value = s.query,
                    onValueChange = vm::onQueryChange,
                    placeholder = "Search all recordings",
                    onSubmit = vm::search,
                    focusRequester = focus,
                )
            }
            if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

            when {
                s.error != null -> Text(s.error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(20.dp))
                s.submitted.isEmpty() -> EmptyState(
                    icon = Icons.AutoMirrored.Rounded.ManageSearch,
                    title = "Search by meaning",
                    body = "Describe what was said, even in your own words. Results match the idea, not just exact words.",
                    action = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EXAMPLES.forEach { ex ->
                                SuggestionChip(onClick = { vm.onQueryChange(ex); vm.search() }, label = { Text(ex) })
                            }
                        }
                    },
                )
                s.results.isEmpty() && !s.loading -> EmptyState(
                    icon = Icons.Rounded.SearchOff,
                    title = "No matches",
                    body = "Try describing it differently, or check that the recording has finished processing.",
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(s.grouped, key = { it.second.first().mediaId }) { (title, hits) ->
                        RecordingGroup(title, hits, s.submitted, onOpenAt)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingGroup(title: String, hits: List<Hit>, query: String, onOpenAt: (Hit) -> Unit) {
    ElevatedCard(colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MediaThumb(seed = hits.first().mediaId, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${hits.size} moment${if (hits.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            hits.forEach { h ->
                Surface(
                    onClick = { onOpenAt(h) },
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TimestampPill(h.matchMs)
                        Text(highlight(h.snippet, query), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
