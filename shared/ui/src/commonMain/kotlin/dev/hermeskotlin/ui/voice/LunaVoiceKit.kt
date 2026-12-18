package dev.hermeskotlin.ui.voice

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Luna's voice kit: the pieces the voice chat, live calls, the call screens and the assistant panel share, after the
 * mockup's Talk phone (luna-moonlight.html): the full moon and what it does, the gold level bars, the round glass
 * controls with their names under them, the captions' glass card and the centred top bar.
 */

/** A phone mic's quiet range, opened up so the moon's rings and the bars still visibly move with it. */
internal fun lunaVoiceLevel(level: Float): Float = sqrt((level * 4f).coerceIn(0f, 1f))

/**
 * The moon for a voice chat in [state]: always full; rings ripple out with your voice while it listens, its glow follows
 * Hermes's voice ([speakingLevel]) while it speaks, and the gold arc turns while it connects, transcribes or works. Muted,
 * or waiting for a press (push to talk, Talk), it rests.
 */
internal fun lunaVoiceOrbState(state: VoiceChatState, speakingLevel: Float): MoonOrbState = when {
    state.muted -> MoonOrbState.Full
    state.phase == VoicePhase.Listening && state.waitingToTalk -> MoonOrbState.Full
    state.phase == VoicePhase.Listening -> MoonOrbState.Listening(lunaVoiceLevel(state.level))
    state.phase == VoicePhase.Speaking -> MoonOrbState.Speaking(speakingLevel.coerceIn(0f, 1f))
    state.phase == VoicePhase.Connecting || state.phase == VoicePhase.Transcribing || state.phase == VoicePhase.Thinking ->
        MoonOrbState.Thinking
    else -> MoonOrbState.Full
}

/**
 * How strongly Hermes's voice is heard while [speaking]: the replies' audio has no level of its own here, so it swells
 * and settles like speech, calmly. Still (a middle level) with reduced motion or in battery saver.
 */
@Composable
internal fun rememberLunaSpeakingLevel(speaking: Boolean): Float {
    if (!speaking || !lunaMotionAllowed()) return if (speaking) 0.6f else 0f
    val wave by rememberInfiniteTransition(label = "speaking").animateFloat(
        0f, 1f, infiniteRepeatable(tween(SPEAKING_SWELL_MS, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "swell",
    )
    return 0.35f + 0.55f * wave
}

/** The full moon of a voice screen, [size] across, for [state]; a bot's [picture] sits on it instead of the craters. */
@Composable
internal fun LunaVoiceMoon(state: VoiceChatState, size: Dp, modifier: Modifier = Modifier) {
    val settings = dev.hermeskotlin.ui.LocalAppSettings.current
    if (settings.look4.avatar && !settings.eInk4.enabled) {
        dev.hermeskotlin.ui.look4.Look4SpeakingAvatar(settings.look4.avatarModel, state.phase == VoicePhase.Speaking && !state.muted, size, modifier)
        return
    }
    val speaking = rememberLunaSpeakingLevel(state.phase == VoicePhase.Speaking && !state.muted)
    MoonOrb(size, lunaVoiceOrbState(state, speaking), modifier, phase = MoonPhase.Full)
}

/**
 * A row of gold bars under the moon (the mockup's `.levels`): they rise with your voice while it listens and move with
 * Hermes's while it speaks; otherwise they lie low. Muted, they go grey and still.
 */
@Composable
internal fun LunaVoiceLevels(state: VoiceChatState, modifier: Modifier = Modifier) {
    val listening = state.phase == VoicePhase.Listening && !state.muted && !state.waitingToTalk
    val speaking = state.phase == VoicePhase.Speaking && !state.muted
    val level by animateFloatAsState(if (listening) lunaVoiceLevel(state.level) else 0f, spring(stiffness = Spring.StiffnessMediumLow))
    val motion = lunaMotionAllowed()
    val time: Float = if (speaking && motion) {
        val t by rememberInfiniteTransition(label = "levels").animateFloat(
            0f, 1f, infiniteRepeatable(tween(LEVELS_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart), label = "wave",
        )
        t
    } else {
        remember { mutableFloatStateOf(0.25f) }.floatValue
    }
    val high = Theme[colors][accentHigh]
    val gold = Theme[colors][accent]
    val grey = Theme[colors][textTertiary]
    Canvas(modifier.height(44.dp).widthIn(min = 164.dp).clearAndSetSemantics {}) {
        val bar = 4.dp.toPx()
        val gap = 4.dp.toPx()
        val tall = 40.dp.toPx()
        val total = LEVEL_BARS.size * bar + (LEVEL_BARS.size - 1) * gap
        val start = (size.width - total) / 2
        // The gold of the dock's Talk button, a touch lit: a plain colour per bar (a gradient brush here drew black).
        val bars = lerp(gold, high, 0.3f)
        LEVEL_BARS.forEachIndexed { i, h ->
            val scale = when {
                state.muted -> 0f
                listening -> 0.12f + 0.88f * level
                // Each bar on its own beat, as the mockup's are.
                speaking -> 0.4f + 0.6f * ((sin((time + i * 0.13f) * 2f * PI.toFloat()) + 1f) / 2f)
                else -> 0f
            }
            val height = (tall * h * scale).coerceAtLeast(bar)
            val x = start + i * (bar + gap)
            val top = (size.height - height) / 2
            if (state.muted || (!listening && !speaking)) {
                drawRoundRect(grey.copy(alpha = 0.45f), Offset(x, top), Size(bar, height), CornerRadius(bar / 2))
            } else {
                drawRoundRect(bars, Offset(x, top), Size(bar, height), CornerRadius(bar / 2))
            }
        }
    }
}

/** How a [LunaVoiceButton] looks: plain glass, lit (on, as Mute is while muted), End's danger, or Answer's gold. */
internal enum class LunaVoiceTone { Plain, On, End, Answer }

/**
 * A round glass control with its name under it (the mockup's `.tc`): [size] across inside a touch target at least as
 * big. [toggled] makes it a switch for screen readers (Mute, Captions); [description] is what they read.
 */
@Composable
internal fun LunaVoiceButton(
    icon: ImageVector,
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: LunaVoiceTone = LunaVoiceTone.Plain,
    size: Dp = 68.dp,
    description: String = name,
    toggled: Boolean? = null,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = CircleShape
    val ink = when (tone) {
        LunaVoiceTone.Plain -> Theme[colors][text]
        LunaVoiceTone.On -> Theme[colors][accentText]
        LunaVoiceTone.End -> Theme[colors][danger]
        LunaVoiceTone.Answer -> Theme[colors][onAccent]
    }
    val goldHigh = Theme[colors][accentHigh]
    val gold = Theme[colors][accent]
    val goldLow = Theme[colors][accentLow]
    val circle = when (tone) {
        LunaVoiceTone.Plain -> Modifier.glass(shape, Theme[colors][surface2])
        LunaVoiceTone.On -> Modifier.clip(shape).background(Theme[colors][accentSoft]).border(1.dp, Theme[colors][accentStroke], shape)
        LunaVoiceTone.End -> Modifier.clip(shape).background(Theme[colors][dangerSoft]).border(1.dp, Theme[colors][danger].copy(alpha = 0.4f), shape)
        // The gold sphere of the dock's Talk button: lit from the top left.
        LunaVoiceTone.Answer -> Modifier.clip(shape).drawBehind {
            drawCircle(
                Brush.radialGradient(
                    0f to goldHigh, 0.52f to gold, 1f to goldLow,
                    center = Offset(this.size.width * 0.34f, this.size.height * 0.28f),
                    radius = this.size.minDimension,
                ),
            )
        }
    }
    Column(
        modifier
            .widthIn(min = MinTouchTarget)
            .alpha(if (enabled) 1f else 0.45f)
            .then(
                if (toggled != null) {
                    Modifier.toggleable(toggled, interaction, indication = null, enabled = enabled, role = Role.Switch) { onClick() }
                } else {
                    Modifier.clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                },
            )
            .semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(size).then(circle).indicationFor(interaction, ink),
            contentAlignment = Alignment.Center,
        ) {
            UnstyledIcon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(if (size >= 64.dp) 24.dp else 22.dp))
        }
        Text(
            name,
            style = Theme[typography][caption].copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
            color = Theme[colors][textSecondary],
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun Modifier.indicationFor(interaction: MutableInteractionSource, ink: androidx.compose.ui.graphics.Color): Modifier =
    this.then(Modifier.indication(interaction, rememberHoverIndication(ink, CircleShape)))

/** One speaker's words in the captions' card: [current] words in the full ink, earlier ones in the secondary. */
@Immutable
internal data class LunaCaption(val who: String, val words: String, val current: Boolean = true, val lines: Int = 5)

/**
 * The captions' glass card (the mockup's `.talk-caption`): each speaker's name small over their words, oldest first,
 * so your words come before Hermes's. A long line shows its end. [timed] replaces the last line with a live call's
 * words as they're heard.
 */
@Composable
internal fun LunaCaptionCard(
    lines: List<LunaCaption>,
    modifier: Modifier = Modifier,
    timed: (@Composable () -> Unit)? = null,
    compact: Boolean = false,
) {
    if (lines.isEmpty() && timed == null) return
    val verticalPadding = if (compact) 4.dp else 14.dp
    Column(
        modifier.glass(RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        lines.forEach { line ->
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!compact) LunaCaptionWho(line.who)
                val words = remember(line.words, line.current) {
                    tail(line.words, if (line.current) CAPTION_CURRENT_CHARS else CAPTION_EARLIER_CHARS)
                }
                val speakerInk = Theme[colors][textTertiary]
                Text(
                    buildAnnotatedString {
                        if (compact) {
                            withStyle(SpanStyle(color = speakerInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)) {
                                append(line.who)
                                append("  ")
                            }
                        }
                        append(words)
                    },
                    style = Theme[typography][body].copy(fontSize = 15.sp, lineHeight = 22.sp),
                    color = if (line.current) Theme[colors][text] else Theme[colors][textSecondary],
                    maxLines = if (compact) line.lines.coerceAtMost(2) else line.lines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        timed?.invoke()
    }
}

/** A speaker's name over their words: small, in sentence case. */
@Composable
internal fun LunaCaptionWho(who: String) {
    Text(
        who,
        style = Theme[typography][caption].copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
        color = Theme[colors][textTertiary],
        maxLines = 1,
    )
}

/**
 * A voice screen's top bar (the mockup's Talk header): [leading] on the left, a Sora title over a one-line [subtitle]
 * in the middle ([name] over [subtitle]), and [trailing] on the right; the title stays centred whatever sits on either side.
 */
@Composable
internal fun LunaVoiceTopBar(
    name: String,
    subtitle: String?,
    leading: @Composable RowScope.() -> Unit,
    trailing: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically, content = leading)
        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically, content = trailing)
        Column(
            Modifier.padding(horizontal = 104.dp).semantics(mergeDescendants = true) { heading() },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                name,
                style = Theme[typography][dev.hermeskotlin.designsystem.heading].copy(fontSize = 16.sp, lineHeight = 20.sp),
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = Theme[typography][caption].copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = Theme[colors][textTertiary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** A small glass pill with a status dot (the mockup's `.pill`): the line's state on a call screen. */
@Composable
internal fun LunaStatusPill(words: String, modifier: Modifier = Modifier, live: Boolean = true) {
    Row(
        modifier
            .heightIn(min = 30.dp)
            .glass(CircleShape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (live) Theme[colors][success] else Theme[colors][textTertiary]))
        Text(
            words,
            style = Theme[typography][caption].copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
            color = Theme[colors][textSecondary],
            maxLines = 1,
        )
    }
}

/** The tool Hermes is running for the request, as a glass pill with the working arc. */
@Composable
internal fun LunaWorkingPill(tool: String, modifier: Modifier = Modifier) {
    Row(
        modifier.glass(CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Spinner(Modifier.size(12.dp))
        Text(tool, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The bars' heights as shares of the tallest, as the mockup draws them. */
private val LEVEL_BARS = listOf(.25f, .4f, .55f, .35f, .7f, .9f, .6f, .8f, 1f, .75f, .5f, .85f, .95f, .6f, .45f, .7f, .55f, .35f, .5f, .3f, .2f)

private const val LEVELS_CYCLE_MS = 2_600
private const val SPEAKING_SWELL_MS = 1_300
private const val CAPTION_CURRENT_CHARS = 170
private const val CAPTION_EARLIER_CHARS = 120
