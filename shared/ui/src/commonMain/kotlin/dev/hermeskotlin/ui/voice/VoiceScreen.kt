package dev.hermeskotlin.ui.voice

import androidx.compose.ui.draw.alpha
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Captions
import com.composables.icons.lucide.CaptionsOff
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Keyboard
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.MicOff
import com.composables.icons.lucide.Repeat1
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.chat.LocalReplySpeaker
import dev.hermeskotlin.ui.chat.LocalReplySpeakerPicture
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A voice chat over the whole screen, after the mockup's Talk phone: the sky with a large full moon that ripples with
 * your voice and glows with Hermes's, a state line and what to do, gold level bars, the captions in a glass card (your
 * words, then Hermes's), and round glass controls at the bottom: Mute (or push to talk's Talk and Send), Captions, Type
 * (or Skip, Send now and Repeat while they apply), the camera where there is one, and End in danger. Where the chat
 * listens hands-free, by push to talk or by Talk, the three show as a segmented control over them ([onInputMode]).
 * The chevron (or Back) folds it to the panel above the chat; Type ends the call for the keyboard.
 */
@Composable
internal fun VoiceScreen(
    /** Showing and taking Back; false while it fades out. */
    active: Boolean,
    chatTitle: String,
    state: VoiceChatState,
    /** Hermes's last reply, shown dimmed until something new is said. */
    lastReply: String?,
    captions: Boolean,
    onToggleCaptions: () -> Unit,
    onMinimize: () -> Unit,
    onSkip: () -> Unit,
    onMute: () -> Unit,
    onEnd: () -> Unit,
    onType: () -> Unit,
    /** Sends what's been heard without waiting for the pause. */
    onSendNow: () -> Unit = {},
    /** Plays the last spoken line again (VoiceController.repeatLast). */
    onRepeat: () -> Unit = {},
    /** Takes a photo for the next thing said (voice mode with the camera); null where there's no camera. */
    onCamera: (() -> Unit)? = null,
    /** Photos waiting for the next thing said. */
    photos: Int = 0,
    /** What the call's replies held that's better seen than heard (LiveCallViews.kt); null for none. */
    visuals: LiveCallVisuals? = null,
    /** A tap brings a call on standby back (VoiceController.wakeLive). */
    onWake: () -> Unit = {},
    /** Switches how the chained chat takes what's said, from the next turn on; null hides the choice. */
    onInputMode: ((VoiceInputMode) -> Unit)? = null,
    /** What you said last, shown over Hermes's words while it answers; kept from [state]'s captions as they come. */
    heard: String? = null,
    mobileControls: Boolean = !isDesktop,
) {
    PlatformBackHandler(enabled = active, onBack = onMinimize)
    // This phone's cutting in and noise line, tuned while the chat runs (ListeningTuning).
    var tuning by rememberSaveable { mutableStateOf(false) }
    val tunable = listeningTunable(state) && mobileControls
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .skyBackground(stars = true)
            // Swallows taps so nothing reaches the chat beneath, without becoming a button itself.
            .pointerInput(Unit) { detectTapGestures {} }
            .semantics { isTraversalGroup = true },
    ) {
        val roomy = maxHeight >= 600.dp
        val compact = maxHeight <= 400.dp && maxWidth <= 480.dp
        // Leave room for both speakers' captions and the mode picker as text grows or the window gets shorter.
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val stageFraction = when {
            roomy -> 0.34f
            compact && !state.voice4Note.isNullOrBlank() -> 0.18f
            else -> 0.21f
        }
        val stage = (maxHeight * (stageFraction / fontScale)).coerceIn(64.dp, 336.dp)
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Vertical)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val output = state.audioOutput.takeIf { active }
            LunaVoiceTopBar(
                name = stringResource(Res.string.voice_chat),
                subtitle = chatTitle,
                leading = { IconButton(Lucide.ChevronDown, stringResource(Res.string.voice_show_chat), onClick = onMinimize) },
                trailing = {
                    CallAudioOutputButton(output) { description, icon, open -> IconButton(icon, description, onClick = open) }
                    if (tunable) {
                        IconButton(
                            Lucide.SlidersHorizontal,
                            stringResource(if (tuning) Res.string.listen_tuning_hide else Res.string.listen_tuning_show),
                            onClick = { tuning = !tuning },
                        )
                    }
                },
                modifier = Modifier.widthIn(max = 640.dp).then(if (state.spoken4Decision != null) Modifier.alpha(0.45f) else Modifier),
            )
            AnimatedVisibility(tuning && tunable, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                ListeningTuning(state, Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            }
            // A request held for the go-ahead dims the stage behind its card, as a scrim would: the call waits on the answer.
            val holding = state.spoken4Decision != null
            val held = if (holding) Modifier.alpha(0.3f) else Modifier
            if (compact && holding) {
                // The cover has no room for the stage beside the card: the question takes its place.
            } else if (compact) {
                // Share a row so the caption still has space above the mode picker and call controls.
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val noted = !state.voice4Note.isNullOrBlank()
                    VoiceStage(state, onSkip, onSendNow, Modifier.size(if (noted) 56.dp else 72.dp).then(held))
                    VoiceStatus(state, Modifier.weight(1f).then(held), hintLines = if (noted) 1 else 2)
                }
            } else {
                VoiceStage(state, onSkip, onSendNow, Modifier.padding(top = if (roomy) 16.dp else 4.dp).height(if (holding) (stage * 0.4f).coerceAtLeast(64.dp) else stage).then(held))
                VoiceStatus(state, Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 24.dp).then(held), hintLines = if (holding) 0 else 2)
            }
            AnimatedVisibility(state.working != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                LunaWorkingPill(state.working.orEmpty(), Modifier.padding(top = 10.dp).widthIn(max = 300.dp))
            }
            if (roomy && !holding) LunaVoiceLevels(state, Modifier.padding(top = 14.dp))
            VoiceCaptions(
                state,
                lastReply,
                captions,
                heard,
                Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().then(held),
                roomy,
                compact,
            )
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // A reply about to play with the volume all but off says so (VoiceOutputLine).
                SpokenVolumeNotice()
                // Only noise heard, or the phone's microphone took over (voice4, Voice4VoiceNote.kt).
                Voice4VoiceNote(state.voice4Note, compact = compact)
                // This phone picked and Kokoro not here yet: the phone's voice reads meanwhile, and a tap gets it (kokoro4).
                Kokoro4VoiceHint(state.live, compact = compact)
                Spoken4DecisionCard(state.spoken4Decision, listening = state.phase == VoicePhase.Listening, compact = compact)
                // Standby, a phone call's pause, the call's tasks and what's better seen than heard (round 3).
                LiveCallScreenExtras(state, visuals.takeIf { captions }, onWake)
                if (onInputMode != null && !state.live && mobileControls && !(compact && holding)) Box(held) { VoiceModeChoice(state.inputMode, onInputMode) }
            }
            // Still there to mute or end the call, a step back behind the decision.
            Box(if (state.spoken4Decision != null && !compact) Modifier.alpha(0.6f) else Modifier) {
                VoiceControls(state, captions, onToggleCaptions, onSkip, onMute, onEnd, onType, onSendNow, onRepeat, onCamera, photos, roomy)
            }
        }
    }
}

@Composable
private fun VoiceStatus(state: VoiceChatState, modifier: Modifier, hintLines: Int = 2) {
    // No live region: the label flips with every breath you take, and the mic could hear TalkBack say so.
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label(state),
            style = Theme[typography][heading].copy(fontSize = 24.sp, lineHeight = 29.sp, letterSpacing = (-0.015).em),
            color = Theme[colors][text],
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (hintLines > 0) Text(
            hintText(state),
            style = Theme[typography][bodySmall].copy(fontSize = 13.sp, lineHeight = 18.sp),
            color = Theme[colors][textTertiary],
            textAlign = TextAlign.Center,
            maxLines = hintLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/**
 * The moon on its stage, large and full. A tap on it does what the moment offers: sends or talks in push to talk and
 * Talk, or skips the reply being read. The mood of the last reply (Settings › Voice › Mood tags) rings it in its tint.
 */
@Composable
private fun VoiceStage(state: VoiceChatState, onSkip: () -> Unit, onSendNow: () -> Unit, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // The rings ripple out to 1.7 times the moon: it takes a little over half the stage.
        val moon = min(maxHeight, maxWidth) * 0.55f
        val picture = LocalReplySpeakerPicture.current
        val mood = moodTint(state.mood).takeUnless { state.muted }
        val talk = talkButton(state)
        val tap: Pair<String, () -> Unit>? = when {
            talk != null -> stringResource(talk.label) to onSendNow
            !state.live && state.phase == VoicePhase.Speaking -> stringResource(Res.string.voice_skip_reply) to onSkip
            else -> null
        }
        Box(
            Modifier
                .size(moon)
                .then(
                    if (tap == null) Modifier
                    else Modifier.clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = tap.first, onClick = tap.second),
                )
                .then(
                    if (mood == null) Modifier
                    else Modifier.drawBehind {
                        drawCircle(mood.copy(alpha = 0.7f), radius = size.minDimension / 2 + 8.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            LunaVoiceMoon(state, moon)
            if (picture != null) {
                Image(picture, contentDescription = null, modifier = Modifier.size(moon * 0.92f).clip(CircleShape), contentScale = ContentScale.Crop)
            }
        }
    }
}

/**
 * The captions' card: while you talk, your words; while Hermes answers, what you said over its words. Before anything
 * is said, Hermes's last reply, dimmed. Squeezed, it loses the oldest words rather than the newest.
 */
@Composable
private fun VoiceCaptions(
    state: VoiceChatState,
    lastReply: String?,
    captions: Boolean,
    heard: String?,
    modifier: Modifier,
    roomy: Boolean,
    compact: Boolean,
) {
    val said = state.caption
    val mine = said != null && !state.captionIsVoice
    var yours by remember { mutableStateOf(heard) }
    LaunchedEffect(said, mine) { if (mine) yours = said }
    // Clipped outside its padding, so the card's soft shadow (Dawn) isn't cut to a hard band.
    val verticalPadding = if (roomy) 12.dp else 4.dp
    Box(modifier.clipToBounds().padding(horizontal = 20.dp, vertical = verticalPadding), contentAlignment = Alignment.TopCenter) {
        if (!captions) return@Box
        val you = stringResource(Res.string.voice_you)
        val bot = LocalReplySpeaker.current?.name ?: "Hermes"
        // A live call's voice shows as it's heard, what a barge-in cut off dimmed (TimedCaptionLine).
        val timed = state.calls3.voiceCaption?.takeIf { said != null && !mine && state.live && it.text.isNotBlank() }
        val lines = when {
            mine -> listOf(LunaCaption(you, said.orEmpty()))
            said != null -> listOfNotNull(
                yours?.takeIf { it.isNotBlank() }?.let { LunaCaption(you, it, current = false, lines = 2) },
                LunaCaption(bot, said).takeIf { timed == null },
            )
            yours != null && state.phase == VoicePhase.Thinking -> listOf(LunaCaption(you, yours.orEmpty()))
            lastReply != null -> listOf(LunaCaption(bot, lastReply, current = false, lines = 4))
            else -> emptyList()
        }
        // The current speaker gets the space when the cover can only fit one caption.
        val displayed = when {
            !compact -> lines
            timed != null -> emptyList()
            else -> lines.takeLast(1)
        }
        LunaCaptionCard(
            displayed,
            Modifier.fillMaxWidth(),
            timed = timed?.let { { TimedCaptionLine(bot, it, big = false) } },
            compact = compact,
        )
    }
}

/** Hands-free, push to talk or Talk, for the chained chat; the change applies from the next turn. */
@Composable
private fun VoiceModeChoice(mode: VoiceInputMode, onInputMode: (VoiceInputMode) -> Unit) {
    val names = mapOf(
        VoiceInputMode.Automatic to stringResource(Res.string.port_voice_input_automatic),
        VoiceInputMode.PushToTalk to stringResource(Res.string.port_voice_input_push_to_talk),
        VoiceInputMode.Talk to stringResource(Res.string.port_voice_input_talk),
    )
    SegmentedControl(
        options = VoiceInputMode.entries,
        selected = mode,
        onSelect = onInputMode,
        optionLabel = { names.getValue(it) },
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
    )
}

/** One control of the bottom row: its icon, short name, what screen readers say, and what it does. */
private class VoiceControl(
    val icon: ImageVector,
    val name: String,
    val description: String,
    val onClick: () -> Unit,
    val tone: LunaVoiceTone = LunaVoiceTone.Plain,
    val toggled: Boolean? = null,
)

/**
 * The round controls along the bottom, each in an equal share of the row, End always last: Mute (or push to talk's
 * Talk and Send), Captions, Type (or Skip, Send now and Repeat while they apply), the camera, End.
 */
@Composable
private fun VoiceControls(
    state: VoiceChatState,
    captions: Boolean,
    onToggleCaptions: () -> Unit,
    onSkip: () -> Unit,
    onMute: () -> Unit,
    onEnd: () -> Unit,
    onType: () -> Unit,
    onSendNow: () -> Unit,
    onRepeat: () -> Unit,
    onCamera: (() -> Unit)?,
    photos: Int,
    roomy: Boolean,
) {
    val talk = talkButton(state)
    val first: VoiceControl? = when {
        talk != null -> stringResource(talk.label).let {
            VoiceControl(talk.icon, it, it, onSendNow, if (talk == TalkButton.Send) LunaVoiceTone.On else LunaVoiceTone.Plain)
        }
        canMuteVoice(state) -> VoiceControl(
            if (state.muted) Lucide.MicOff else Lucide.Mic,
            stringResource(if (state.muted) Res.string.voice_unmute else Res.string.voice_mute),
            muteControlLabel(state),
            onMute,
            if (state.muted) LunaVoiceTone.On else LunaVoiceTone.Plain,
            toggled = state.muted,
        )
        else -> null
    }
    val captionsControl = VoiceControl(
        if (captions) Lucide.Captions else Lucide.CaptionsOff,
        stringResource(Res.string.luna_voice_captions),
        stringResource(if (captions) Res.string.voice_hide_captions else Res.string.voice_show_captions),
        onToggleCaptions,
        toggled = captions,
    )
    // Skip and Send now are only there for a moment, so they stand in for Type meanwhile.
    val third = when {
        !state.live && state.phase == VoicePhase.Speaking ->
            VoiceControl(Lucide.SkipForward, stringResource(Res.string.luna_voice_skip), stringResource(Res.string.voice_skip_reply), onSkip)
        canSendNow(state) -> stringResource(Res.string.voice_send_now).let { VoiceControl(Lucide.ArrowUp, it, it, onSendNow) }
        canRepeatNow(state) -> stringResource(Res.string.port2_vo_repeat).let { VoiceControl(Lucide.Repeat1, it, it, onRepeat) }
        else -> VoiceControl(Lucide.Keyboard, stringResource(Res.string.luna_voice_type), stringResource(Res.string.voice_type_instead), onType)
    }
    // The camera: a photo goes with the next thing said (a question, or a request a live call hands over).
    val camera = onCamera?.takeIf { state.phase != VoicePhase.Connecting }?.let {
        VoiceControl(
            Lucide.Camera,
            stringResource(Res.string.luna_voice_camera),
            if (photos > 0) pluralStringResource(Res.plurals.live_calls_voice_photos_waiting, photos, photos)
            else stringResource(Res.string.live_calls_voice_camera),
            it,
            if (photos > 0) LunaVoiceTone.On else LunaVoiceTone.Plain,
        )
    }
    val endName = stringResource(Res.string.voice_end)
    val end = VoiceControl(Lucide.X, endName, stringResource(Res.string.voice_end_chat), onEnd, LunaVoiceTone.End)
    // An empty slot keeps the others where they were while Mute isn't offered yet (connecting).
    val controls: List<VoiceControl?> = listOf(first, captionsControl, third, camera, end).filterIndexed { i, c -> i == 0 || c != null }
    BoxWithConstraints(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        val count = controls.size
        val side = if (count <= 3) 32.dp else if (count == 4) 16.dp else 8.dp
        val share = (maxWidth - side * 2) / count
        val size: Dp = (share - 8.dp).coerceIn(52.dp, if (roomy) 68.dp else 56.dp)
        val top = if (roomy) 14.dp else 8.dp
        val bottom = if (roomy) 40.dp else 12.dp
        Row(
            Modifier.fillMaxWidth().padding(start = side, end = side, top = top, bottom = bottom),
            verticalAlignment = Alignment.Top,
        ) {
            controls.forEach { control ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    if (control == null) {
                        Spacer(Modifier.size(size))
                    } else {
                        LunaVoiceButton(
                            control.icon,
                            control.name,
                            control.onClick,
                            tone = control.tone,
                            size = size,
                            description = control.description,
                            toggled = control.toggled,
                        )
                    }
                }
            }
        }
    }
}

/** The last [max] characters of [text] or so, starting on a word, after "…"; short text as is. */
internal fun tail(text: String, max: Int): String {
    val trimmed = text.trim()
    if (trimmed.length <= max) return trimmed
    val cut = trimmed.takeLast(max)
    val start = cut.indexOf(' ').takeIf { it in 0 until max / 3 }?.plus(1) ?: 0
    return "…" + cut.substring(start)
}
