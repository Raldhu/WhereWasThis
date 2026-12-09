package com.example.wherewasthis.ui.player

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.wherewasthis.data.Hit
import com.example.wherewasthis.ui.common.EmptyState
import com.example.wherewasthis.ui.common.PillTextField
import com.example.wherewasthis.ui.common.TimestampPill
import com.example.wherewasthis.ui.common.formatMs
import com.example.wherewasthis.ui.common.highlight

/** Landscape + hidden system bars while fullscreen; restores both when leaving (or leaving the screen). */
@Composable
private fun FullscreenEffect(fullscreen: Boolean) {
    val activity = LocalActivity.current ?: return
    val view = LocalView.current
    DisposableEffect(fullscreen) {
        val controller = WindowCompat.getInsetsController(activity.window, view)
        if (fullscreen) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private data class TabSpec(val label: String, val icon: ImageVector)

private val TABS = listOf(
    TabSpec("Ask", Icons.Rounded.AutoAwesome),
    TabSpec("Search", Icons.Rounded.Search),
    TabSpec("Transcript", Icons.AutoMirrored.Rounded.Notes),
)

private val SUGGESTIONS = listOf(
    "What are the main points?",
    "What examples or stories were mentioned?",
    "Were any recommendations given?",
)

@Composable
fun PlayerScreen(vm: PlayerViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    var fullscreen by rememberSaveable { mutableStateOf(false) }
    FullscreenEffect(fullscreen)
    BackHandler(enabled = fullscreen) { fullscreen = false }

    if (fullscreen) {
        VideoPlayer(
            vm, state, fullscreen = true,
            onToggleFullscreen = { fullscreen = false },
            onBack = { fullscreen = false },
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    Scaffold { padding ->
        Column(
            Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize(),
        ) {
            VideoPlayer(
                vm, state, fullscreen = false,
                onToggleFullscreen = { fullscreen = true },
                onBack = onBack,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
            Header(state, showClear = tab == 0 && state.ask.turns.isNotEmpty(), onClear = vm::clearConversation)
            SecondaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface) {
                TABS.forEachIndexed { i, t ->
                    Tab(
                        selected = tab == i,
                        onClick = { tab = i },
                        text = { Text(t.label) },
                        icon = { Icon(t.icon, null, Modifier.size(20.dp)) },
                    )
                }
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> AskTab(state.ask, vm::onInputChange, { vm.ask(it) }, vm::stop, vm::seekTo)
                    1 -> SearchTab(state.search, vm::onQueryChange, vm::search, vm::seekTo)
                    2 -> TranscriptTab(state, vm::seekTo)
                }
            }
        }
    }
}

@Composable
private fun Header(state: PlayerState, showClear: Boolean, onClear: () -> Unit) {
    Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(state.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                state.durationMs?.let { formatMs(it) },
                state.transcript.takeIf { it.isNotEmpty() }?.let { "${it.size} transcript lines" },
            ).joinToString("  ·  ")
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (showClear) {
            TextButton(onClick = onClear) {
                Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("New chat")
            }
        }
    }
}

// ---------------------------------------------------------------- Ask

@Composable
private fun AskTab(s: AskState, onChange: (String) -> Unit, onAsk: (String) -> Unit, onStop: () -> Unit, onSeek: (Long) -> Unit) {
    val listState = rememberLazyListState()
    val last = s.turns.lastOrNull()
    // Keep the newest content in view while the answer streams in.
    LaunchedEffect(s.turns.size, last?.answer?.length, last?.streaming) {
        if (s.turns.isNotEmpty()) listState.animateScrollToItem(s.turns.lastIndex, scrollOffset = Int.MAX_VALUE / 2)
    }

    Column(Modifier.fillMaxSize()) {
        if (s.turns.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center) {
                EmptyState(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Ask about this recording",
                    body = "Answers cite the exact moments they come from. Tap a timestamp to jump there.",
                    action = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SUGGESTIONS.forEach { q ->
                                SuggestionChip(onClick = { onAsk(q) }, label = { Text(q) }, icon = { Icon(Icons.Rounded.Lightbulb, null, Modifier.size(16.dp)) })
                            }
                        }
                    },
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                itemsIndexed(s.turns) { _, t -> TurnView(t, onSeek) }
            }
        }
        Composer(s.input, s.streaming, onChange, { onAsk(s.input) }, onStop)
    }
}

@Composable
private fun Composer(input: String, streaming: Boolean, onChange: (String) -> Unit, onSend: () -> Unit, onStop: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            PillTextField(
                value = input,
                onValueChange = onChange,
                placeholder = "Where did they talk about…?",
                onSubmit = onSend,
                leadingIcon = Icons.Rounded.AutoAwesome,
                imeAction = ImeAction.Send,
                trailing = {},
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            if (streaming) {
                FilledTonalIconButton(onClick = onStop, modifier = Modifier.size(52.dp)) { Icon(Icons.Rounded.Stop, "Stop") }
            } else {
                FilledIconButton(onClick = onSend, enabled = input.isNotBlank(), modifier = Modifier.size(52.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.Send, "Ask")
                }
            }
        }
    }
}

@Composable
private fun TurnView(t: Turn, onSeek: (Long) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Question bubble, right-aligned
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp),
                modifier = Modifier.widthIn(max = 300.dp),
            ) { Text(t.question, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyLarge) }
        }
        // Answer, with assistant avatar
        Row {
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    t.answer.isEmpty() && t.streaming -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            t.status ?: if (t.sources.isEmpty()) "Searching the recording…" else "Found ${t.sources.size} moments, writing answer…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    t.answer.isNotEmpty() -> CitedAnswer(t.answer + if (t.streaming) " ▍" else "", t.sources, onSeek)
                    !t.streaming && t.error == null -> Text("Stopped.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                t.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                if (!t.streaming && t.sources.isNotEmpty() && t.error == null) SourcesRow(t, onSeek)
            }
        }
    }
}

/** Renders the answer with each [n] citation as a tappable amber timestamp that seeks to source n. */
@Composable
private fun CitedAnswer(answer: String, sources: List<Hit>, onSeek: (Long) -> Unit) {
    val c = MaterialTheme.colorScheme
    val linkStyle = TextLinkStyles(SpanStyle(color = c.onTertiaryContainer, background = c.tertiaryContainer, fontWeight = FontWeight.SemiBold))
    val text = buildAnnotatedString {
        var last = 0
        Regex("""\[(\d+)]""").findAll(answer).forEach { m ->
            append(answer.substring(last, m.range.first))
            val hit = sources.getOrNull(m.groupValues[1].toInt() - 1)
            if (hit != null) {
                withLink(LinkAnnotation.Clickable("cite", linkStyle) { onSeek(hit.matchMs) }) {
                    append(" ▶ ${formatMs(hit.matchMs)} ")
                }
            } else {
                append(m.value)
            }
            last = m.range.last + 1
        }
        append(answer.substring(last))
    }
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun SourcesRow(t: Turn, onSeek: (Long) -> Unit) {
    // Cited sources first; uncited ones are still useful "related moments".
    val ordered = t.sources.withIndex().sortedBy { (i, _) -> if ((i + 1) in t.cited) 0 else 1 }
    Text("Moments", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ordered, key = { it.value.chunkId }) { (i, hit) ->
            val cited = (i + 1) in t.cited
            Surface(
                onClick = { onSeek(hit.matchMs) },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = if (cited) BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary) else null,
                modifier = Modifier.width(220.dp),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TimestampPill(hit.matchMs, emphasized = cited)
                        if (cited) {
                            Spacer(Modifier.width(6.dp))
                            Text("Cited", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                    Text(hit.snippet, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Search

@Composable
private fun SearchTab(s: SearchState, onChange: (String) -> Unit, onSearch: () -> Unit, onSeek: (Long) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PillTextField(s.query, onChange, "Search this recording", onSearch, Modifier.padding(16.dp))
        if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            s.error != null -> Text(s.error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            s.submitted.isEmpty() -> EmptyState(
                icon = Icons.AutoMirrored.Rounded.ManageSearch,
                title = "Find a moment",
                body = "Search by meaning: \"the part about pricing\" finds it even if they said \"cost\".",
            )
            s.results.isEmpty() && !s.loading -> EmptyState(Icons.Rounded.SearchOff, "No matches", "Try describing it differently.")
            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(s.results, key = { _, h -> h.chunkId }) { i, h ->
                    ElevatedCard(
                        onClick = { onSeek(h.matchMs) },
                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TimestampPill(h.matchMs, emphasized = i == 0)
                                Spacer(Modifier.weight(1f))
                                if (i == 0) Text("Best match", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                            }
                            Text(highlight(h.snippet, s.submitted), style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Transcript

@Composable
private fun TranscriptTab(state: PlayerState, onSeek: (Long) -> Unit) {
    val segments = state.transcript
    val active = remember(segments, state.positionMs) { segments.indexOfLast { it.startMs <= state.positionMs } }
    val listState = rememberLazyListState()
    // Follow playback only while playing, so reading/scrolling while paused isn't interrupted.
    LaunchedEffect(active, state.isPlaying) {
        if (state.isPlaying && active >= 0) listState.animateScrollToItem(maxOf(active - 2, 0))
    }

    when {
        !state.transcriptLoaded -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        segments.isEmpty() -> EmptyState(Icons.AutoMirrored.Rounded.Notes, "No transcript", "This recording has no transcribed speech.")
        else -> LazyColumn(state = listState, contentPadding = PaddingValues(12.dp)) {
            itemsIndexed(segments) { i, seg ->
                val isActive = i == active
                val c = MaterialTheme.colorScheme
                Row(
                    Modifier.fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(if (isActive) c.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                        .clickable { onSeek(seg.startMs) }
                        .height(IntrinsicSize.Min),
                ) {
                    // Accent bar marks the line being spoken.
                    Box(Modifier.width(3.dp).fillMaxHeight().background(if (isActive) c.primary else Color.Transparent))
                    Text(
                        formatMs(seg.startMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isActive) c.primary else c.tertiary,
                        modifier = Modifier.padding(start = 10.dp, top = 10.dp).width(52.dp),
                    )
                    Text(
                        seg.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isActive) c.onSurface else c.onSurfaceVariant,
                        fontWeight = if (isActive) FontWeight.Medium else null,
                        modifier = Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
            }
        }
    }
}
