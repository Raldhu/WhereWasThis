package com.example.wherewasthis.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.wherewasthis.data.Media
import com.example.wherewasthis.ui.common.EmptyState
import com.example.wherewasthis.ui.common.MediaThumb
import com.example.wherewasthis.ui.theme.LocalExtraColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: LibraryViewModel, onOpen: (Media) -> Unit, onSearch: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val baseUrl by vm.prefs.baseUrl.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Media?>(null) }
    val listState = rememberLazyListState()
    val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }

    // System document picker filtered to audio + video. No storage permission needed.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::upload) }
    val pick = { picker.launch(arrayOf("audio/*", "video/*")) }

    Scaffold(
        floatingActionButton = {
            AnimatedVisibility(state.uploadProgress == null) {
                ExtendedFloatingActionButton(
                    onClick = pick,
                    expanded = fabExpanded,
                    icon = { Icon(Icons.Rounded.Add, null) },
                    text = { Text("Add recording") },
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = vm::pullRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item { Header(count = state.media.count { it.isReady }, onSearch = onSearch, onSettings = { showSettings = true }) }

                state.uploadProgress?.let { p -> item { UploadCard(p) } }

                (state.actionError ?: state.error)?.let { err ->
                    item { ErrorBanner(err, onRetry = vm::pullRefresh, onSettings = { showSettings = true }) }
                }

                when {
                    state.loading -> item {
                        Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { CircularProgressIndicator() }
                    }
                    state.media.isEmpty() && state.error == null -> item {
                        EmptyState(
                            icon = Icons.Rounded.VideoLibrary,
                            title = "Your library is empty",
                            body = "Add a lecture, meeting, podcast or talk. We'll transcribe it so you can ask where anything was said and jump right to it.",
                            action = { FilledTonalButton(onClick = pick) { Text("Add your first recording") } },
                        )
                    }
                    else -> {
                        item {
                            Text(
                                "Recordings",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        items(state.media, key = { it.id }) { m ->
                            MediaCard(
                                m,
                                onClick = { onOpen(m) },
                                onDelete = { confirmDelete = m },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        var url by remember { mutableStateOf(baseUrl) }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            icon = { Icon(Icons.Rounded.Dns, null) },
            title = { Text("Server") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(url, { url = it }, label = { Text("Backend URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Emulator: http://10.0.2.2:8000\nPhone via USB (adb reverse): http://localhost:8000\nPhone on same Wi-Fi: http://<PC-IP>:8000\nOnline demo (read-only): https://wherewasthis.onrender.com",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { vm.setServer(url); showSettings = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Cancel") } },
        )
    }

    confirmDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            icon = { Icon(Icons.Rounded.DeleteOutline, null) },
            title = { Text("Delete recording?") },
            text = { Text("\"${m.title}\" and its transcript will be permanently removed.") },
            confirmButton = {
                TextButton(
                    onClick = { vm.delete(m.id); confirmDelete = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Header(count: Int, onSearch: () -> Unit, onSettings: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("WhereWasThis", style = MaterialTheme.typography.headlineMedium)
                Text(
                    if (count == 0) "Find any moment in your recordings"
                    else "$count recording${if (count == 1) "" else "s"} ready to search",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Server settings") }
        }
        // Looks like a search field; opens the dedicated search screen.
        Surface(
            onClick = onSearch,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text("Search across all recordings", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun UploadCard(progress: Float) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CloudUpload, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Uploading… ${(progress * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
                Text("Keep the app open until the upload finishes", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun ErrorBanner(message: String, onRetry: () -> Unit, onSettings: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(12.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            Row(Modifier.align(Alignment.End).padding(top = 8.dp)) {
                TextButton(onClick = onSettings) { Text("Server settings") }
                TextButton(onClick = onRetry) { Text("Retry") }
            }
        }
    }
}

@Composable
private fun MediaCard(m: Media, onClick: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    ElevatedCard(
        onClick = onClick,
        enabled = m.isReady,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            MediaThumb(seed = m.id, durationMs = m.durationMs)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    m.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                StatusPill(m)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
        if (m.isProcessing) {
            // Real progress while transcribing; indeterminate while queued/indexing.
            val p = m.progress
            val mod = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            if (p != null) LinearProgressIndicator(progress = { p }, modifier = mod) else LinearProgressIndicator(mod)
        }
        if (m.status == "failed" && m.error != null) {
            Text(
                m.error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun StatusPill(m: Media) {
    val c = MaterialTheme.colorScheme
    val (label, color) = when (m.status) {
        "queued" -> "Queued" to c.onSurfaceVariant
        "transcribing" -> (m.progress?.let { "Transcribing ${(it * 100).toInt()}%" } ?: "Transcribing…") to c.primary
        "indexing" -> "Indexing…" to c.primary
        "ready" -> "Ready to search" to LocalExtraColors.current.success
        "failed" -> "Failed" to c.error
        else -> m.status to c.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = CircleShape, color = color, modifier = Modifier.size(8.dp)) {}
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

