package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.listen4.Listen4Capture
import dev.hermeskotlin.core.voice.listen4.Listen4CaptureProblem
import dev.hermeskotlin.core.voice.listen4.Listen4CaptureState
import dev.hermeskotlin.core.voice.listen4.Listen4PlaybackCapture
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/*
 * Settings › Voice › Dictation › Other apps' audio (listen4, phone only, off by default): Android's playback capture,
 * written down on the phone, and the transcript put in a new chat only when asked.
 */

/** The phone's playback capture, when this build has one. */
@Composable
internal fun rememberListen4Capture(): Listen4PlaybackCapture? = remember {
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Listen4PlaybackCapture>() }.getOrNull()
}

/**
 * Other apps' audio, written down on the phone: the switch (off), and while it's on, Start and Stop, where it stands,
 * and the transcript with Put in a new chat and Clear.
 */
@Composable
internal fun Listen4PlaybackRows(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    capture: Listen4PlaybackCapture? = rememberListen4Capture(),
    phone: Boolean = !isDesktop,
) {
    if (!phone) return
    SwitchRow(
        title = stringResource(Res.string.listen4_playback_title),
        detail = stringResource(Res.string.listen4_playback_detail),
        checked = settings.listen4.playbackCapture,
        onCheckedChange = { on -> listen4Update(onUpdate) { it.copy(playbackCapture = on) } },
    )
    if (!settings.listen4.playbackCapture) return
    Divider()
    if (capture == null || !capture.supported()) {
        InfoRow(stringResource(Res.string.listen4_playback_title), stringResource(Res.string.listen4_playback_unsupported))
        return
    }
    val now by capture.capture.collectAsState()
    Listen4CaptureCard(now, capture)
}

@Composable
private fun Listen4CaptureCard(now: Listen4Capture, capture: Listen4PlaybackCapture) {
    val microphone = rememberMicrophonePermission()
    var micRefused by remember { mutableStateOf(false) }
    val busy = now.state == Listen4CaptureState.Asking || now.state is Listen4CaptureState.Capturing || now.state == Listen4CaptureState.Finishing
    val failed = now.state is Listen4CaptureState.Failed
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.listen4_capture_heading), style = Theme[typography][body], color = Theme[colors][text])
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                if (busy) Spinner(Modifier.padding(top = 2.dp).size(14.dp))
                Text(
                    listen4StatusText(now),
                    style = Theme[typography][bodySmall],
                    color = if (failed) Theme[colors][warning] else Theme[colors][textSecondary],
                )
            }
            if (micRefused) Text(stringResource(Res.string.listen4_capture_mic_needed), style = Theme[typography][bodySmall], color = Theme[colors][warning])
        }
        if (now.transcript.isNotBlank()) {
            // Sunk into the card: the page's own colour inside a hairline, in Night, Dawn and E Ink alike.
            val shape = RoundedCornerShape(Theme[radii][radiusMedium])
            Box(
                Modifier.fillMaxWidth()
                    .clip(shape)
                    .background(Theme[colors][background])
                    .border(1.dp, Theme[colors][stroke], shape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                SelectionContainer {
                    // The end of a long transcript: what was heard last is what's worth seeing as it comes.
                    Text(
                        listen4Tail(now.transcript),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][text],
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                Button(stringResource(Res.string.listen4_capture_stop), onClick = capture::stop, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
            } else {
                Button(
                    stringResource(Res.string.listen4_capture_start),
                    onClick = {
                        micRefused = false
                        microphone.withMicrophone(onDenied = { micRefused = true }) { capture.start() }
                    },
                    size = ButtonSize.Small,
                    variant = if (now.transcript.isBlank()) ButtonVariant.Primary else ButtonVariant.Secondary,
                )
                if (now.transcript.isNotBlank()) {
                    Button(stringResource(Res.string.listen4_capture_to_chat), onClick = { capture.toNewChat() }, size = ButtonSize.Small)
                    Button(stringResource(Res.string.listen4_capture_clear), onClick = capture::clear, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                }
            }
        }
    }
}

@Composable
private fun listen4StatusText(now: Listen4Capture): String = when (val s = now.state) {
    Listen4CaptureState.Idle -> stringResource(Res.string.listen4_capture_idle)
    Listen4CaptureState.Asking -> stringResource(Res.string.listen4_capture_asking)
    is Listen4CaptureState.Capturing ->
        if (s.heardSound) stringResource(Res.string.listen4_capture_listening)
        else stringResource(Res.string.listen4_capture_silent)
    Listen4CaptureState.Finishing -> stringResource(Res.string.listen4_capture_finishing)
    Listen4CaptureState.Done ->
        if (now.transcript.isBlank()) stringResource(Res.string.listen4_capture_nothing)
        else stringResource(Res.string.listen4_capture_done)
    is Listen4CaptureState.Failed -> when (s.problem) {
        Listen4CaptureProblem.Refused -> stringResource(Res.string.listen4_capture_refused)
        Listen4CaptureProblem.NoModel -> stringResource(Res.string.listen4_capture_no_model)
        Listen4CaptureProblem.Capture -> stringResource(Res.string.listen4_capture_failed)
        Listen4CaptureProblem.Transcription -> stringResource(Res.string.listen4_capture_transcribe_failed)
    }
}

/** The last [max] characters of [transcript], from a word's start, with an ellipsis in front when cut. */
internal fun listen4Tail(transcript: String, max: Int = 600): String {
    val trimmed = transcript.trim()
    if (trimmed.length <= max) return trimmed
    val cut = trimmed.substring(trimmed.length - max)
    val start = cut.indexOf(' ').takeIf { it in 0 until 40 }?.plus(1) ?: 0
    return "…" + cut.substring(start)
}
