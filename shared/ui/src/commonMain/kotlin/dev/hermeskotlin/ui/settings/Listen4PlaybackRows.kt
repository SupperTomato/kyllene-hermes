@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.designsystem.fade
import com.composables.icons.lucide.ToggleRight
import androidx.compose.foundation.layout.FlowRow
import com.composables.icons.lucide.CircleStop
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.Lucide
import com.composeunstyled.UnstyledIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.heightIn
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
    val live = capture?.takeIf { settings.listen4.playbackCapture && it.supported() }?.capture?.collectAsState()?.value
    if (live == null || (live.transcript.isBlank() && live.state !is Listen4CaptureState.Capturing && live.state != Listen4CaptureState.Finishing)) {
        Listen4PlaybackFacts()
    }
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
            Text(stringResource(Res.string.listen4_capture_heading), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
            Row(
                Modifier.padding(top = 2.dp).then(
                    if (failed) Modifier.fillMaxWidth().background(Theme[colors][warning].fade(0.18f), RoundedCornerShape(Theme[radii][radiusMedium]))
                        .border(1.dp, Theme[colors][warning].fade(0.5f), RoundedCornerShape(Theme[radii][radiusMedium]))
                        .padding(horizontal = 12.dp, vertical = 10.dp) else Modifier,
                ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                when {
                    busy -> Spinner(Modifier.padding(top = 2.dp).size(14.dp))
                    failed -> UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.padding(top = 1.dp).size(18.dp))
                    now.state == Listen4CaptureState.Done -> UnstyledIcon(Lucide.CircleCheck, contentDescription = null, tint = Theme[colors][success], modifier = Modifier.padding(top = 2.dp).size(15.dp))
                }
                Text(
                    listen4StatusText(now),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][text],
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
        FlowRow(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (busy) {
                Button(stringResource(Res.string.listen4_capture_stop), onClick = capture::stop, variant = ButtonVariant.Tonal,
                    leadingIcon = Lucide.Square, modifier = Modifier.heightIn(min = 48.dp))
            } else {
                Button(
                    stringResource(Res.string.listen4_capture_start),
                    onClick = {
                        micRefused = false
                        microphone.withMicrophone(onDenied = { micRefused = true }) { capture.start() }
                    },
                    // The page's one gold action until there's a transcript; then sending it on is.
                    variant = if (now.transcript.isBlank()) ButtonVariant.Primary else ButtonVariant.Tonal,
                    leadingIcon = Lucide.AudioLines,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                if (now.transcript.isNotBlank()) {
                    Button(stringResource(Res.string.listen4_capture_to_chat), onClick = { capture.toNewChat() }, leadingIcon = Lucide.MessageSquarePlus, modifier = Modifier.heightIn(min = 48.dp))
                    Button(stringResource(Res.string.listen4_capture_clear), onClick = capture::clear, variant = ButtonVariant.Ghost, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
        }
    }
}

/** The four things to know before using it, one short line each with its icon. */
@Composable
private fun Listen4PlaybackFacts() {
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((icon, words) in listOf(
            Lucide.ToggleRight to Res.string.port4_polish5_l4_switch,
            Lucide.ShieldCheck to Res.string.port4_polish5_l4_fact_ask,
            Lucide.AppWindow to Res.string.port4_polish5_l4_fact_apps,
            Lucide.Smartphone to Res.string.port4_polish5_l4_fact_local,
            Lucide.CircleStop to Res.string.port4_polish5_l4_fact_stop,
        )) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.padding(top = 1.dp).size(16.dp))
                // The switch's own line leads, a step firmer: it is the one people misread.
                val lead = words == Res.string.port4_polish5_l4_switch
                Text(stringResource(words), style = Theme[typography][bodySmall].copy(fontWeight = if (lead) FontWeight.SemiBold else FontWeight.Normal),
                    color = Theme[colors][text], modifier = Modifier.weight(1f))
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
