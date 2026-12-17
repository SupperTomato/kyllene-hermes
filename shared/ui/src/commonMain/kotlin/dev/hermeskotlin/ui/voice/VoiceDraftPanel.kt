package dev.hermeskotlin.ui.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.rememberChangingConfigurations
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The voice message being recorded in parts, over the composer: how long it is, Record more or Pause, play it back,
 * Discard, and Write it down, which sends its words as one message. Shows while [draft]'s panel is open.
 */
@Composable
internal fun VoiceDraftPanel(draft: VoiceDraftController?, onWriteDown: () -> Unit, modifier: Modifier = Modifier) {
    draft ?: return
    val state = draft.state.collectAsState().value
    // Leaving the app stops the microphone and keeps what was said; a turn of the phone isn't leaving.
    val changingConfigurations = rememberChangingConfigurations()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (!changingConfigurations()) draft.pause() }
    AnimatedVisibility(state.open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        VoiceDraftView(state, draft, onWriteDown, modifier)
    }
}

@Composable
private fun VoiceDraftView(state: VoiceDraftState, draft: VoiceDraftController, onWriteDown: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.listen_draft_title),
                style = Theme[typography][body],
                fontWeight = FontWeight.SemiBold,
                color = Theme[colors][textColor],
                modifier = Modifier.weight(1f),
            )
            Text(
                when {
                    state.writing -> stringResource(Res.string.listen_draft_writing)
                    state.recording -> stringResource(Res.string.listen_draft_recording, clock(state.millis))
                    else -> stringResource(Res.string.listen_draft_parts, state.parts, clock(state.millis))
                },
                style = Theme[typography][caption],
                color = if (state.recording) Theme[colors][danger] else Theme[colors][textTertiary],
            )
        }
        state.error?.let { error ->
            Text(briefError(error), style = Theme[typography][caption], color = Theme[colors][danger])
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.recording) {
                Button(stringResource(Res.string.listen_draft_pause), onClick = draft::pause, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Pause)
            } else {
                Button(
                    stringResource(if (state.hasAudio) Res.string.listen_draft_continue else Res.string.listen_draft_record),
                    onClick = draft::record,
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Mic,
                    enabled = !state.writing,
                )
            }
            if (state.hasAudio) {
                Button(
                    stringResource(if (state.playing) Res.string.listen_draft_stop else Res.string.listen_draft_play),
                    onClick = draft::play,
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    leadingIcon = if (state.playing) Lucide.Square else Lucide.Play,
                    enabled = !state.recording && !state.writing,
                )
            }
            Button(
                stringResource(Res.string.listen_draft_discard),
                onClick = { if (state.hasAudio) draft.discard() else draft.close() },
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
                leadingIcon = Lucide.Trash2,
                enabled = !state.writing,
            )
            if (state.hasAudio) {
                Button(
                    stringResource(Res.string.listen_draft_done),
                    onClick = onWriteDown,
                    size = ButtonSize.Small,
                    loading = state.writing,
                )
            }
        }
    }
}

/** "1:05": minutes and seconds. */
internal fun clock(millis: Long): String {
    val seconds = millis / 1_000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
