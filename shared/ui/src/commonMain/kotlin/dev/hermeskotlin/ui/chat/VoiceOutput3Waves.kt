package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.media.AudioWave
import dev.hermeskotlin.core.media.AudioWaveCache
import dev.hermeskotlin.core.media.AudioWaveDecoder
import dev.hermeskotlin.core.media.PlaySource
import dev.hermeskotlin.core.media.playedBars
import dev.hermeskotlin.core.media.poolPeaks
import dev.hermeskotlin.core.media.waveBarCount
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.ui.LocalAppSettings

/** The chat's waveforms, by clip key, so scrolling back doesn't decode a clip twice. */
private val waves = AudioWaveCache()

/** The platform's decoder for waveforms; null where there's none (the desktop). */
internal expect fun platformAudioWaveDecoder(): AudioWaveDecoder?

/**
 * [media]'s waveform and measured length (Settings › Voice › Waveforms on audio clips): at once for a clip already in
 * memory, else once it has been played ([started]), so opening a chat never downloads its clips. Null until then.
 */
@Composable
internal fun rememberAudioWave(media: PlayableMedia, resolve: (suspend () -> PlaySource)?, started: Boolean): AudioWave? {
    if (!LocalAppSettings.current.voiceOutput3.waveforms) return null
    val decoder = remember { platformAudioWaveDecoder() } ?: return null
    var wave by remember(media.key) { mutableStateOf(waves.get(media.key)) }
    val ready = media.bytes != null || started
    LaunchedEffect(media.key, ready) {
        if (wave != null || !ready) return@LaunchedEffect
        val source = media.bytes?.let { PlaySource.Bytes(it) } ?: runCatching { resolve?.invoke() }.getOrNull() ?: return@LaunchedEffect
        val decoded = decoder.decode(source)
        waves.put(media.key, decoded)
        wave = decoded
    }
    return wave
}

/** The status line with the clip's measured length added while it isn't playing ("Audio · MP3 · 0:42"). */
internal fun statusWithLength(line: String, state: PlaybackState, wave: AudioWave?): String {
    val length = wave?.durationMs?.takeIf { it > 0 } ?: return line
    return if (state.key == null) "$line · ${formatPlayTime(length)}" else line
}

/**
 * The clip as bars of its loudness, the played part in the accent colour, tapped or dragged to move (a slider to a
 * screen reader), from the start edge in right-to-left layouts too. [onSeek] null: drawn only (not loaded yet).
 */
@Composable
internal fun AudioWaveBar(peaks: FloatArray, state: PlaybackState, durationMs: Long, onSeek: ((Long) -> Unit)?) {
    val duration = state.durationMs?.takeIf { it > 0 } ?: durationMs.takeIf { it > 0 }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = dragging ?: duration?.let { (state.positionMs.toFloat() / it).coerceIn(0f, 1f) } ?: 0f
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val played = Theme[colors][accent]
    val rest = Theme[colors][surface3]
    fun at(x: Float, width: Int): Float = (x / width).coerceIn(0f, 1f).let { if (rtl) 1f - it else it }
    val seek = onSeek?.takeIf { duration != null }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .semantics {
                stateDescription = playTimeLabel(state.positionMs, duration)
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (seek != null) {
                    setProgress { target ->
                        seekPosition(target, duration)?.let(seek)
                        true
                    }
                }
            }
            .then(
                if (seek == null) Modifier else Modifier
                    .pointerInput(duration, rtl) { detectTapGestures { o -> seekPosition(at(o.x, size.width), duration)?.let(seek) } }
                    .pointerInput(duration, rtl) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = at(it.x, size.width) },
                            onDragEnd = {
                                dragging?.let { f -> seekPosition(f, duration)?.let(seek) }
                                dragging = null
                            },
                            onDragCancel = { dragging = null },
                            onHorizontalDrag = { change, _ -> dragging = at(change.position.x, size.width) },
                        )
                    },
            ),
    ) {
        val bar = 3.dp.toPx()
        val gap = 2.dp.toPx()
        val count = waveBarCount(size.width, bar, gap)
        if (count == 0) return@Canvas
        val values = poolPeaks(peaks, count)
        val filled = playedBars(fraction, count)
        val least = 2.dp.toPx()
        values.forEachIndexed { i, v ->
            val h = (least + v * (size.height - least)).coerceAtMost(size.height)
            val x = if (rtl) size.width - (i + 1) * (bar + gap) + gap else i * (bar + gap)
            drawRoundRect(if (i < filled) played else rest, Offset(x, (size.height - h) / 2), Size(bar, h), CornerRadius(bar / 2))
        }
    }
}
