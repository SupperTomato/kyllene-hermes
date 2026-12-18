package dev.hermeskotlin.ui.calls

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.title
import dev.hermeskotlin.ui.voice.LunaCaption
import dev.hermeskotlin.ui.voice.LunaCaptionCard
import dev.hermeskotlin.ui.voice.LunaStatusPill
import dev.hermeskotlin.ui.voice.LunaVoiceButton
import dev.hermeskotlin.ui.voice.LunaVoiceMoon
import dev.hermeskotlin.ui.voice.LunaVoiceTone
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.MicOff
import com.composables.icons.lucide.Phone
import com.composables.icons.lucide.PhoneOff
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.ui.voice.CallAudioOutputButton
import dev.hermeskotlin.ui.voice.muteControlLabel
import dev.hermeskotlin.ui.voice.VoicePhase
import dev.hermeskotlin.ui.components.ProvideAppWords
import kotlinx.coroutines.delay
import kotlin.time.TimeSource
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.LocalAccentPalette
import dev.hermeskotlin.designsystem.PureBlack
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Toast
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.display
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.onAccent
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * The full screen an approval or a question rings with while the phone is locked or its screen is off: who's
 * calling and why, Answer or Decline. Always dark, as calls are. The question itself isn't shown here, over the
 * lock screen: Answer unlocks first, then Hermes asks it on the call ([InCallScreen]), or the chat opens on it.
 */
@Composable
fun IncomingCallScreen(
    caller: String,
    why: String,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    /** Decline with a note (approvals3); null hides it. [typedNote]: a typed note too, not just the quick ones. */
    onDeclineNote: ((String) -> Unit)? = null,
    typedNote: Boolean = false,
) {
    val settings = koinInject<SettingsStore>().settings.collectAsState().value ?: return
    val palette = dev.hermeskotlin.ui.rememberAppAccent(settings.accent)
    hermesTheme(palette)(dev.hermeskotlin.ui.darkStyleScheme(settings)) {
        CompositionLocalProvider(LocalAccentPalette provides palette) {
            ProvideAppWords { IncomingCallView(caller, why, onAnswer, onDecline, onDeclineNote, typedNote) }
        }
    }
}

/** The screen itself, stateless so previews can draw it: the sky, a ringing moon, who's calling and why, Decline and Answer. */
@Composable
internal fun IncomingCallView(
    caller: String,
    why: String,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onDeclineNote: ((String) -> Unit)? = null,
    typedNote: Boolean = false,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().skyBackground(stars = true).windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val moon = (maxHeight * 0.2f).coerceIn(72.dp, 150.dp)
        LunaStatusPill(
            stringResource(Res.string.call_title),
            Modifier.align(Alignment.TopCenter).padding(top = (maxHeight * 0.07f).coerceIn(16.dp, 64.dp)),
        )
        // Who and why in the middle of the space above the buttons, not stranded at the top.
        Column(
            Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 176.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // Rings ripple out round the moon while it rings: room for them around it.
            Box(Modifier.padding(vertical = moon * 0.36f), contentAlignment = Alignment.Center) {
                MoonOrb(moon, MoonOrbState.Listening(0.7f), phase = MoonPhase.Full)
            }
            Text(
                caller,
                style = Theme[typography][title],
                color = Theme[colors][text],
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                why,
                style = Theme[typography][body],
                color = Theme[colors][textSecondary],
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (onDeclineNote != null) {
                Box(Modifier.padding(top = 16.dp)) { dev.hermeskotlin.ui.approvals3.Approvals3DeclineNotes(typedNote, onDeclineNote) }
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 56.dp, end = 56.dp, bottom = 56.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LunaVoiceButton(Lucide.PhoneOff, stringResource(Res.string.call_decline), onDecline, tone = LunaVoiceTone.End, size = 72.dp)
            LunaVoiceButton(Lucide.Phone, stringResource(Res.string.call_answer), onAnswer, tone = LunaVoiceTone.Answer, size = 72.dp)
        }
    }
}

/**
 * A call picked up: Hermes on the line. Who it is, how long it's been, what's being said as captions, and
 * Mute and End, as a phone call shows them. No chat behind it; Hermes asks and listens by voice.
 */
@Composable
fun InCallScreen(model: PhoneCallModel) {
    val settings = koinInject<SettingsStore>().settings.collectAsState().value ?: return
    val state = model.state.collectAsState().value ?: return
    val palette = dev.hermeskotlin.ui.rememberAppAccent(settings.accent)
    // The call's length, from when it was picked up.
    val since = remember { TimeSource.Monotonic.markNow() }
    val seconds by produceState(0L) {
        while (true) {
            value = since.elapsedNow().inWholeSeconds
            delay(1_000)
        }
    }
    hermesTheme(palette)(dev.hermeskotlin.ui.darkStyleScheme(settings)) {
        CompositionLocalProvider(LocalAccentPalette provides palette) {
            ProvideAppWords { InCallView(state, seconds, onMute = model::toggleMute, onEnd = model::hangUp) }
        }
    }
}

/**
 * The call screen itself, stateless so previews can draw it: the voice screen's look, on the sky. Who's on the line
 * with the call's state and length under a full moon that ripples and glows with the voices, the captions in a glass
 * card, and Mute, End and the audio output as round controls.
 */
@Composable
internal fun InCallView(state: PhoneCallState, seconds: Long, onMute: () -> Unit, onEnd: () -> Unit) {
    val voice = state.voice
    BoxWithConstraints(
        Modifier.fillMaxSize().skyBackground(stars = true).windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val moon = (maxHeight * 0.2f).coerceIn(64.dp, 168.dp)
        Column(
            Modifier.fillMaxSize().padding(top = (maxHeight * 0.06f).coerceIn(12.dp, 56.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.padding(vertical = moon * 0.36f), contentAlignment = Alignment.Center) {
                if (state.ended) {
                    // At rest once it's over; no alpha layer, which would clip its glow to a square.
                    MoonOrb(moon, MoonOrbState.Full, phase = MoonPhase.Full)
                } else {
                    LunaVoiceMoon(voice, moon)
                }
                state.picture?.let { picture ->
                    Image(picture, contentDescription = null, modifier = Modifier.size(moon * 0.92f).clip(CircleShape), contentScale = ContentScale.Crop)
                }
            }
            Text(
                state.caller,
                style = Theme[typography][title],
                color = Theme[colors][text],
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Text(
                callStatusText(callStatus(state, seconds)),
                style = Theme[typography][body],
                color = if (state.ended) Theme[colors][textTertiary] else Theme[colors][textSecondary],
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp),
            )
            // What was said last, as captions: Hermes's words, or yours; an error in its place says what went wrong.
            val caption = state.error ?: voice.caption
            // Clipped outside the padding, so the card's soft shadow (Dawn) isn't cut to a band.
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 28.dp), contentAlignment = Alignment.TopCenter) {
                if (caption != null && state.error != null) {
                    Text(
                        caption,
                        style = Theme[typography][body],
                        color = Theme[colors][danger],
                        textAlign = TextAlign.Center,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (caption != null) {
                    LunaCaptionCard(
                        listOf(LunaCaption(if (voice.captionIsVoice) "Hermes" else stringResource(Res.string.voice_you), caption, lines = 6)),
                        Modifier.fillMaxWidth(),
                    )
                }
            }
            CallControls(state, voice, onMute, onEnd)
        }
    }
}

/** Mute, End and the audio output (when there's a choice of two or more), End in the middle when all three show. */
@Composable
private fun CallControls(state: PhoneCallState, voice: dev.hermeskotlin.ui.voice.VoiceChatState, onMute: () -> Unit, onEnd: () -> Unit) {
    val output = voice.audioOutput.takeUnless { state.ended }
    val routes = output?.state?.collectAsState()?.value
    val showOutput = (routes?.routes?.size ?: 0) >= 2
    var audioError by remember(output) { mutableStateOf(0) }
    LaunchedEffect(audioError) {
        if (audioError != 0) {
            delay(4_000)
            audioError = 0
        }
    }
    // A live call mutes from the start; the chained chat once it listens.
    val mutable = !state.ended && (voice.live || voice.phase != VoicePhase.Off && voice.phase != VoicePhase.Connecting)
    val threeButtons = mutable && showOutput
    val sidePadding = if (threeButtons) 16.dp else 48.dp
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (audioError != 0) {
            Toast(
                stringResource(Res.string.call_audio_output_error),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = sidePadding),
            horizontalArrangement = when {
                threeButtons -> Arrangement.spacedBy(8.dp)
                mutable || showOutput -> Arrangement.SpaceBetween
                else -> Arrangement.Center
            },
        ) {
            val slot = if (threeButtons) Modifier.weight(1f) else Modifier
            if (mutable) {
                LunaVoiceButton(
                    if (voice.muted) Lucide.MicOff else Lucide.Mic,
                    stringResource(if (voice.muted) Res.string.voice_unmute else Res.string.voice_mute),
                    onMute,
                    slot,
                    tone = if (voice.muted) LunaVoiceTone.On else LunaVoiceTone.Plain,
                    size = 72.dp,
                    description = muteControlLabel(voice),
                    toggled = voice.muted,
                )
            }
            LunaVoiceButton(Lucide.PhoneOff, stringResource(Res.string.voice_end), onEnd, slot, tone = LunaVoiceTone.End, size = 72.dp)
            CallAudioOutputButton(
                output,
                above = true,
                modifier = slot,
                onError = { failed -> audioError = if (failed) audioError + 1 else 0 },
            ) { description, icon, open ->
                LunaVoiceButton(icon, description, open, size = 72.dp)
            }
        }
    }
}

/** Under the caller: the call's state, or its length with what Hermes is doing now. */
internal fun callStatus(state: PhoneCallState, seconds: Long): CallStatus {
    val voice = state.voice
    if (state.ended) return CallStatus.Ended
    val length = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    val doing = when (voice.phase) {
        VoicePhase.Off, VoicePhase.Connecting -> return CallStatus.Connecting
        VoicePhase.Listening -> if (voice.muted) CallStatus.Doing.Muted else CallStatus.Doing.Listening
        VoicePhase.Transcribing -> CallStatus.Doing.Listening
        VoicePhase.Thinking -> if (voice.working != null) CallStatus.Doing.Working else CallStatus.Doing.Thinking
        VoicePhase.Speaking -> CallStatus.Doing.Speaking
    }
    return CallStatus.Live(length, doing, voice.working.takeIf { doing == CallStatus.Doing.Working })
}

/** What [callStatus] found; [callStatusText] words it. */
internal sealed interface CallStatus {
    data object Ended : CallStatus
    data object Connecting : CallStatus

    /** [length] as m:ss; [tool] is what Hermes runs, while [doing] is [Doing.Working]. */
    data class Live(val length: String, val doing: Doing, val tool: String? = null) : CallStatus

    enum class Doing { Listening, Muted, Thinking, Working, Speaking }
}

@Composable
internal fun callStatusText(status: CallStatus): String = when (status) {
    CallStatus.Ended -> stringResource(Res.string.call_ended)
    CallStatus.Connecting -> stringResource(Res.string.voice_connecting)
    is CallStatus.Live -> {
        val doing = when (status.doing) {
            CallStatus.Doing.Listening -> stringResource(Res.string.call_listening)
            CallStatus.Doing.Muted -> stringResource(Res.string.voice_muted)
            CallStatus.Doing.Thinking -> stringResource(Res.string.call_thinking)
            CallStatus.Doing.Working -> stringResource(Res.string.call_working, status.tool.orEmpty())
            CallStatus.Doing.Speaking -> stringResource(Res.string.call_speaking)
        }
        stringResource(Res.string.call_status, status.length, doing)
    }
}

/**
 * Why it rings, in a few words: what the agent waits for, never the command or the question itself. In English,
 * for the call's notification, whose other words are English too; [IncomingCallScreen] shows [callReasonText].
 */
fun callReason(approval: Boolean): String = if (approval) "Needs your approval" else "Has a question for you"

/** Why a call the agent placed rings, over the lock screen: not what it's about, which Hermes says on the line. */
fun agentCallReason(): String = "Calling you"

/** [callReason] in the app's language, for the call screen. */
@Composable
fun callReasonText(approval: Boolean): String =
    stringResource(if (approval) Res.string.call_reason_approval else Res.string.call_reason_question)

/** [agentCallReason] in the app's language, for the call screen. */
@Composable
fun agentCallReasonText(): String = stringResource(Res.string.call_reason_agent)
