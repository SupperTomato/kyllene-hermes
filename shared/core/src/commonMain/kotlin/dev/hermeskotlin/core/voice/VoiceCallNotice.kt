package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.chat.SessionUsage
import dev.hermeskotlin.core.chat.TurnUsage
import dev.hermeskotlin.core.chat.compactCount
import kotlin.math.roundToInt

/**
 * What the ongoing notification of a voice chat kept up like a call says, as a phone call's own says who is on the
 * line and how long it has run: how the chat is going, what the turn has spent, how full the context is, and Mute.
 * The words are made where the chat's state is known (the voice controller); the platform only lays them out.
 */
data class VoiceCallNotice(
    /** The call's own line: Listening…, Thinking…, Muted, the tool at work. */
    val line: String,
    /** What this turn has spent and how fast it came ([voiceCallDetail]); null before it has spent anything. */
    val detail: String? = null,
    /** How full the model's context is, e.g. "36% context"; null when the gateway hasn't said. */
    val context: String? = null,
    /** The microphone is off, so the action offers Unmute rather than Mute. */
    val muted: Boolean = false,
    /** Whether Mute is offered at all: not before the chat listens, nor in push to talk, whose microphone is shut. */
    val canMute: Boolean = true,
    /** The words of the Mute or Unmute action, in the app's language. */
    val muteAction: String = "",
    /** When the chat began (epoch ms): the notification's clock counts from it. */
    val startedAt: Long = 0L,
    /** The line being spoken now, fitted to one line, in place of [line] while someone speaks; null for none (R3-4-2). */
    val caption: String? = null,
)

/**
 * "2.4k in · 1.1k out · 96 tok/s": what [turn] spent, and [perSecond] the pace it came at, with [inOut] wording the
 * first two ("%1$s in · %2$s out") and [speed] the last ("%1$d tok/s"). Null while the turn has spent nothing, since a
 * line of zeroes says less than an empty one.
 */
fun voiceCallDetail(turn: TurnUsage?, perSecond: Int?, inOut: (String, String) -> String, speed: (Int) -> String): String? {
    if (turn == null || !turn.any) return null
    val spent = inOut(compactCount(turn.input), compactCount(turn.output))
    return if (perSecond == null) spent else "$spent · ${speed(perSecond)}"
}

/** How full the context window is, in percent, or null when the gateway hasn't said. */
fun voiceCallContextPercent(usage: SessionUsage?): Int? = usage?.contextPercent

/**
 * [output] tokens over [seconds] of the turn so far, in tokens a second. Null before the turn has run a moment, and
 * while it has written nothing: a pace from a sample too short to divide by is noise, not a rate.
 */
fun tokensPerSecond(output: Long, seconds: Double): Int? {
    if (output <= 0 || seconds < 1.0) return null
    return (output / seconds).roundToInt()
}

/** The notification's second line: the turn's spend and the context, whichever are known, joined; null when neither is. */
fun voiceCallSubText(notice: VoiceCallNotice): String? =
    listOfNotNull(notice.detail, notice.context).joinToString(" · ").ifEmpty { null }
