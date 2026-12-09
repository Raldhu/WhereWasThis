package com.example.wherewasthis.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.wherewasthis.ui.common.formatMs
import kotlinx.coroutines.delay

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private const val SKIP_MS = 10_000L
private const val AUTO_HIDE_MS = 3_000L

// Same brand gradient as the rest of the app: indigo -> violet -> amber.
private val SeekGradient = Brush.horizontalGradient(listOf(Color(0xFF6366F1), Color(0xFFA855F7), Color(0xFFF59E0B)))

/**
 * Video surface + custom controls.
 * - Tap the video to show/hide the center buttons (rewind / play-pause / forward); they auto-hide while playing.
 * - Bottom bar: time · gradient seekbar · duration, speed menu, fullscreen toggle.
 * In fullscreen the whole bottom bar also hides with the center buttons (immersive viewing).
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    vm: PlayerViewModel,
    state: PlayerState,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) } // bump to restart the auto-hide timer
    val poke = { interaction++ }

    LaunchedEffect(controlsVisible, state.isPlaying, interaction) {
        if (controlsVisible && state.isPlaying) {
            delay(AUTO_HIDE_MS)
            controlsVisible = false
        }
    }

    val duration = state.playerDurationMs.takeIf { it > 0 } ?: state.durationMs ?: 0L

    Box(
        modifier
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onTap = { controlsVisible = !controlsVisible; poke() }) },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = vm.player
                    useController = false // we draw our own controls in Compose
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (!state.hasVideo) AudioBackdrop(state.isPlaying)

        // Top: back button (hidden with the controls in fullscreen).
        AnimatedVisibility(controlsVisible || !fullscreen, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopStart)) {
            RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", Modifier.padding(8.dp), onClick = onBack)
        }

        // Center: rewind / play-pause / forward: only after a tap.
        AnimatedVisibility(controlsVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Rounded.Replay10, "Back 10 seconds", size = 48.dp) { vm.seekBy(-SKIP_MS); poke() }
                RoundIconButton(
                    if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (state.isPlaying) "Pause" else "Play",
                    size = 64.dp,
                    emphasized = true,
                ) { vm.togglePlay(); poke() }
                RoundIconButton(Icons.Rounded.Forward10, "Forward 10 seconds", size = 48.dp) { vm.seekBy(SKIP_MS); poke() }
            }
        }

        // Bottom: always visible in the inline player; hides with the controls in fullscreen.
        AnimatedVisibility(controlsVisible || !fullscreen, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            BottomBar(
                positionMs = state.positionMs,
                bufferedMs = state.bufferedMs,
                durationMs = duration,
                speed = state.speed,
                fullscreen = fullscreen,
                onSeek = { vm.scrubTo(it); poke() },
                onSpeed = { vm.setSpeed(it); poke() },
                onToggleFullscreen = { onToggleFullscreen(); poke() },
            )
        }
    }
}

@Composable
private fun BottomBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    speed: Float,
    fullscreen: Boolean,
    onSeek: (Long) -> Unit,
    onSpeed: (Float) -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    // Scrim so white text stays readable on bright frames.
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
            .padding(start = 12.dp, end = 4.dp, top = 20.dp, bottom = if (fullscreen) 12.dp else 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TimeLabel(formatMs(positionMs))
            GradientSeekBar(positionMs, bufferedMs, durationMs, onSeek, Modifier.weight(1f).padding(horizontal = 10.dp))
            TimeLabel(formatMs(durationMs))
            SpeedButton(speed, onSpeed)
            IconButton(onClick = onToggleFullscreen) {
                Icon(
                    if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    if (fullscreen) "Exit fullscreen" else "Fullscreen",
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun TimeLabel(text: String) {
    Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun SpeedButton(speed: Float, onSpeed: (Float) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            shape = CircleShape,
            color = if (speed != 1f) Color(0xFFF59E0B) else Color.White.copy(alpha = 0.18f),
            contentColor = if (speed != 1f) Color.Black else Color.White,
            modifier = Modifier.padding(start = 6.dp),
        ) {
            Text(speedLabel(speed), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                "Playback speed",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            SPEEDS.forEach { s ->
                DropdownMenuItem(
                    text = { Text(if (s == 1f) "Normal" else speedLabel(s)) },
                    trailingIcon = { if (s == speed) Icon(Icons.Rounded.Check, null) },
                    onClick = { onSpeed(s); open = false },
                )
            }
        }
    }
}

private fun speedLabel(s: Float) = (if (s % 1f == 0f) "${s.toInt()}" else "$s").trimEnd('0') + "×"

/**
 * Colorful seekbar: gradient fill for played, translucent white for buffered, glowing thumb.
 * Tap to jump; drag to scrub (the thumb follows the finger, the player seeks on release).
 */
@Composable
private fun GradientSeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val enabled = durationMs > 0
    val played = dragFraction ?: if (enabled) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val buffered = if (enabled) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val trackH = with(LocalDensity.current) { (if (dragFraction != null) 6.dp else 4.dp).toPx() }
    val thumbR = with(LocalDensity.current) { (if (dragFraction != null) 9.dp else 7.dp).toPx() }

    Canvas(
        modifier
            .height(28.dp)
            .pointerInput(durationMs) {
                if (!enabled) return@pointerInput
                detectTapGestures { o -> onSeek(((o.x / size.width).coerceIn(0f, 1f) * durationMs).toLong()) }
            }
            .pointerInput(durationMs) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { o -> dragFraction = (o.x / size.width).coerceIn(0f, 1f) },
                    onHorizontalDrag = { change, _ -> dragFraction = (change.position.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { dragFraction?.let { onSeek((it * durationMs).toLong()) }; dragFraction = null },
                    onDragCancel = { dragFraction = null },
                )
            },
    ) {
        val y = size.height / 2
        val r = CornerRadius(trackH / 2)
        val top = Offset(0f, y - trackH / 2)
        drawRoundRect(Color.White.copy(alpha = 0.25f), top, Size(size.width, trackH), r)
        drawRoundRect(Color.White.copy(alpha = 0.45f), top, Size(size.width * buffered, trackH), r)
        // Gradient spans the full width, so the color shows how far along you are.
        drawRoundRect(SeekGradient, top, Size(size.width * played, trackH), r)
        val x = size.width * played
        drawCircle(Color(0xFFF59E0B).copy(alpha = 0.35f), thumbR * 1.8f, Offset(x, y)) // glow
        drawCircle(Color.White, thumbR, Offset(x, y))
    }
}

@Composable
private fun RoundIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    emphasized: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (emphasized) Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFFA855F7))) else Brush.linearGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.45f))))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = ripple(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = Color.White, modifier = Modifier.size(size * 0.55f))
    }
}

/** Shown for audio-only recordings instead of a black box. */
@Composable
private fun BoxScope.AudioBackdrop(playing: Boolean) {
    Box(
        Modifier.matchParentSize().background(
            Brush.linearGradient(listOf(Color(0xFF1E1B4B), Color(0xFF4C1D95), Color(0xFF78350F))),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.GraphicEq,
            null,
            tint = Color.White.copy(alpha = if (playing) 0.9f else 0.5f),
            modifier = Modifier.size(72.dp),
        )
    }
}
