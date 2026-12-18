package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.VoiceOutput3Services
import dev.hermeskotlin.core.voice.engines.KOKORO4_ON_PHONE
import dev.hermeskotlin.core.voice.engines.KokoroPack
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.formatBytes
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/*
 * The voice screen's Kokoro line (round 4, kokoro4): with This phone picked and Kokoro not on the phone yet, one line
 * says the phone's own voice reads meanwhile, with the same one-tap download as Settings › Voice (its size on the
 * button), then its progress and Stop. Nothing in a live call (GPT-Live speaks there), once Kokoro is here, or where
 * there's no Kokoro (the desktop, foss, tests).
 */

/** The line, from the app's settings and Kokoro; nothing where either is missing. */
@Composable
internal fun Kokoro4VoiceHint(live: Boolean, compact: Boolean = false) {
    if (live) return
    val kokoro = remember { runCatching { VoiceOutput3Services.kokoro() }.getOrNull() } ?: return
    val store = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull() } ?: return
    val settings by store.settings.collectAsState()
    if (settings?.speechOutputSource != SpeechOutputSource.OnPhone) return
    val state by kokoro.state.collectAsState()
    if (state == KokoroState.Installed || remember(kokoro) { kokoro.unsupported() } != null) return
    Kokoro4VoiceHintView(state, compact, onDownload = kokoro::download, onStop = kokoro::cancel)
}

/** The line as drawn for [state] (anything but installed): what reads meanwhile, and Download, Stop or Try again. */
@Composable
internal fun Kokoro4VoiceHintView(state: KokoroState, compact: Boolean = false, onDownload: () -> Unit = {}, onStop: () -> Unit = {}) {
    val size = formatBytes(KokoroPack.totalBytes)
    val line = when (state) {
        is KokoroState.Downloading -> stringResource(Res.string.kokoro4_hint_downloading, formatBytes(state.done), formatBytes(state.total))
        is KokoroState.Failed -> stringResource(Res.string.kokoro4_hint_failed)
        else -> stringResource(if (compact) Res.string.kokoro4_hint_short else Res.string.kokoro4_hint, size)
    }
    val failed = state is KokoroState.Failed
    Row(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(vertical = if (compact) 2.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UnstyledIcon(
            if (failed) Lucide.TriangleAlert else Lucide.Download,
            contentDescription = null,
            tint = if (failed) Theme[colors][warning] else Theme[colors][textSecondary],
            modifier = Modifier.size(16.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                line,
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][text],
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (state is KokoroState.Downloading) dev.hermeskotlin.ui.settings.Kokoro4Progress(state.done, state.total)
        }
        when (state) {
            is KokoroState.Downloading -> Button(
                stringResource(Res.string.speng_model_stop),
                onClick = onStop,
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
            )
            is KokoroState.Failed -> Button(
                stringResource(Res.string.kokoro4_hint_retry),
                onClick = onDownload,
                variant = ButtonVariant.Primary,
                size = ButtonSize.Small,
            )
            else -> Button(
                stringResource(Res.string.speng_model_download),
                onClick = onDownload,
                variant = ButtonVariant.Primary,
                size = ButtonSize.Small,
            )
        }
    }
}

/**
 * What a reply's failed speech says on the voice screen: with This phone picked, that nothing on the phone could read
 * it, so it stays text, and what to do; anything else as it came.
 */
internal suspend fun kokoro4Why(message: String?): String? {
    if (message != KOKORO4_ON_PHONE) return message
    return try {
        getString(Res.string.kokoro4_nothing_speaks)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        // No resources (a host test): the plain English line.
        KOKORO4_NOTHING_SPEAKS
    }
}

/** [kokoro4Why]'s line where the app's strings can't be read. */
internal const val KOKORO4_NOTHING_SPEAKS =
    "Nothing on this phone could read this reply aloud, so it stays as text. Download Kokoro in Settings › Voice, or add a voice for its language in Android’s text-to-speech settings."
