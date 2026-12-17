package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.DictationClip
import dev.hermeskotlin.core.voice.DictationClips
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * The gateway dictations of this chat's gateway and profile that weren't written down (DictationClips), over the
 * composer: Retry sends the kept recording again and puts its words in the draft ([onWords]); Delete lets it go.
 */
class DictationClipsModel(
    private val clips: DictationClips,
    private val audio: AudioApi,
    private val scope: CoroutineScope,
    /** The open chat's gateway and profile; null with none open. */
    private val target: () -> Pair<GatewayUrl, String?>?,
    private val prefs: () -> AppSettings,
    private val onWords: (String) -> Unit,
) {
    private val _noWords = MutableStateFlow<Set<String>>(emptySet())

    /** Retried, and the gateway heard no words in them (kept: they're long). */
    val noWords: StateFlow<Set<String>> = _noWords.asStateFlow()
    val retrying: StateFlow<Set<String>> get() = clips.retrying

    init {
        // What an earlier run left is offered from the start.
        scope.launch { clips.load() }
    }

    /** The open chat's gateway and profile, as the strip is keyed. */
    fun targetKey(): String? = target()?.let { (gateway, profile) -> "${gateway.value}\n${profile.orEmpty()}" }

    fun offered(): Flow<List<DictationClip>> = target()?.let { (gateway, profile) -> clips.offered(gateway.value, profile) } ?: flowOf(emptyList())

    fun retry(clip: DictationClip) {
        val (gateway, profile) = target() ?: return
        _noWords.update { it - clip.id }
        scope.launch {
            val result = clips.retry(clip) { audio, mime -> this@DictationClipsModel.audio.transcribe(gateway, audio, mime, profile) } ?: return@launch
            if (result !is ApiResult.Success) return@launch
            if (result.value.isBlank()) {
                _noWords.update { it + clip.id }
                return@launch
            }
            // Into the draft first, then the recording goes.
            onWords(Listening2.finish(result.value, prefs()))
            clips.delete(clip.id)
        }
    }

    fun delete(clip: DictationClip) {
        _noWords.update { it - clip.id }
        scope.launch { clips.delete(clip.id) }
    }

    companion object {
        /** The app's, where it keeps recordings and can transcribe; null in tests and previews. */
        fun fromApp(
            scope: CoroutineScope,
            target: () -> Pair<GatewayUrl, String?>?,
            prefs: () -> AppSettings,
            onWords: (String) -> Unit,
        ): DictationClipsModel? {
            val clips = Listening2.clips() ?: return null
            val audio = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<AudioApi>() }.getOrNull() ?: return null
            return DictationClipsModel(clips, audio, scope, target, prefs, onWords)
        }
    }
}

/** At most this many rows; the rest wait behind them. */
private const val SHOWN = 2

@Composable
internal fun DictationClipsStrip(model: DictationClipsModel?, modifier: Modifier = Modifier) {
    model ?: return
    val key = model.targetKey() ?: return
    val offered by remember(model, key) { model.offered() }.collectAsState(emptyList())
    if (offered.isEmpty()) return
    val retrying by model.retrying.collectAsState()
    val noWords by model.noWords.collectAsState()
    DictationClipsView(offered, retrying, noWords, onRetry = model::retry, onDelete = model::delete, modifier = modifier)
}

/** The rows, drawn from what's kept: a pure view, for the strip and its snapshot. */
@Composable
internal fun DictationClipsView(
    clips: List<DictationClip>,
    retrying: Set<String>,
    noWords: Set<String>,
    onRetry: (DictationClip) -> Unit,
    onDelete: (DictationClip) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (clip in clips.take(SHOWN)) {
            val busy = clip.id in retrying
            // The words first, at full width, so why it failed is read whole; its buttons under them.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UnstyledIcon(Lucide.Mic, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.padding(top = 2.dp).size(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(Res.string.listen2_clip_title),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][textSecondary],
                    )
                    val lastError = clip.lastError
                    val why = when {
                        busy -> stringResource(Res.string.listen2_clip_retrying)
                        clip.id in noWords -> stringResource(Res.string.listen2_clip_no_words)
                        lastError != null -> stringResource(Res.string.listen2_clip_failed, briefError(lastError))
                        else -> stringResource(Res.string.listen2_clip_kept, clock(clip.millis))
                    }
                    Text(
                        why,
                        style = Theme[typography][caption],
                        color = if (lastError != null && !busy) Theme[colors][danger] else Theme[colors][textTertiary],
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            stringResource(Res.string.listen2_clip_retry),
                            onClick = { onRetry(clip) },
                            variant = ButtonVariant.Secondary,
                            size = ButtonSize.Small,
                            leadingIcon = Lucide.RotateCcw,
                            loading = busy,
                            enabled = !busy,
                        )
                        Button(
                            stringResource(Res.string.listen2_clip_delete),
                            onClick = { onDelete(clip) },
                            variant = ButtonVariant.Ghost,
                            size = ButtonSize.Small,
                            leadingIcon = Lucide.Trash2,
                            enabled = !busy,
                        )
                    }
                }
            }
        }
        if (clips.size > SHOWN) {
            Text(
                stringResource(Res.string.listen2_clip_more, clips.size - SHOWN),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
    }
}
