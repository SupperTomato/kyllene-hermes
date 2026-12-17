package dev.hermeskotlin.core.voice

import kotlin.math.roundToInt

/**
 * The output volume a spoken reply plays at, where the device can tell: Android's volume for the stream the reply
 * plays on. A [SpeechPlayer] that knows implements this too.
 */
interface PlaybackVolume {
    /** The volume the next spoken line plays at, 0..1; null when it can't be read. */
    fun spokenVolume(): Float?

    /** Turns that volume up to a level that can be heard, showing the system's volume panel. */
    fun raiseSpokenVolume()
}

/** At or under this a spoken line is all but silent: about 2 of a phone's 16 volume steps. */
const val LOW_SPOKEN_VOLUME = 0.13f

/** How one spoken line ended. */
enum class SpokenLineEnd {
    /** Played to the end. */
    Played,
    /** Skipped, or someone talked over it. */
    Cut,
    /** The voice chat ended while it played: hung up, or its earphones went. */
    HungUp,
}

/**
 * What the phone knows about how one spoken line really played: how much audio it had ([audioMs], null when it
 * couldn't tell, as for a compressed clip), how long sound was coming out ([playedMs]), how it ended, the volume it
 * played at, and what the leveller made of it.
 */
data class SpokenLineFacts(
    val text: String,
    val ended: SpokenLineEnd,
    val audioMs: Long? = null,
    val playedMs: Long = 0,
    val volume: Float? = null,
    val levelDb: Double? = null,
    val gainDb: Double? = null,
) {
    /** Not heard to its end: cut, hung up on, or [MISSING_MS] of it never played. */
    val unfinished: Boolean
        get() = ended != SpokenLineEnd.Played || (audioMs != null && audioMs - playedMs >= MISSING_MS)

    val lowVolume: Boolean get() = volume != null && volume <= LOW_SPOKEN_VOLUME

    companion object {
        /** A line of which this much never reached the speaker wasn't all heard. */
        const val MISSING_MS = 1_000L
    }
}

/**
 * The note the agent gets with the next spoken turn about how its last line played ("" when it played fine), worded
 * for the model. [volumeTold]: it already heard in this chat that the volume is very low. [replayed]: the person played
 * the line again from the phone.
 */
fun spokenLineNote(facts: SpokenLineFacts?, volumeTold: Boolean = false, replayed: Boolean = false): String {
    val parts = mutableListOf<String>()
    if (replayed) parts += REPLAYED_NOTE
    if (facts != null) {
        if (facts.unfinished && facts.ended != SpokenLineEnd.Played) {
            parts += "Your last spoken line was not played to the end (${heardText(facts.playedMs, facts.audioMs)}). If it mattered, say it again, shorter."
        } else if (facts.unfinished) {
            parts += "Part of your last spoken line was not played. If it mattered, say it again, shorter and plainer."
        }
        if (facts.lowVolume && !volumeTold) parts += "The phone's volume was very low as it played: ask them to turn it up."
    }
    return parts.joinToString(" ")
}

/** What the next chat in the same conversation hears about what the last one ended in the middle of. */
fun missedLineNote(facts: SpokenLineFacts): String {
    val text = facts.text.split(SPACE).filter { it.isNotEmpty() }.joinToString(" ")
    val quoted = if (text.length <= QUOTE_CHARS) text else text.take(QUOTE_CHARS).trimEnd() + "…"
    return "On the last voice call in this conversation the user did not hear all of this: \"$quoted\" " +
        "(${heardText(facts.playedMs, facts.audioMs)}). Offer it first, unless they have had it since."
}

/** "they heard about 2 of 9 s": lets the agent tell a line that was too long from one heard and left. */
fun heardText(playedMs: Long, audioMs: Long?): String {
    if (playedMs < 500) return "they heard none of it"
    val heard = (playedMs / 1000.0).roundToInt()
    val total = audioMs?.let { maxOf(1, (it / 1000.0).roundToInt()) } ?: return "they heard about $heard s of it"
    return if (heard >= total) "they heard nearly all of it" else "they heard about $heard of $total s"
}

/** The person played the agent's last line again. */
const val REPLAYED_NOTE = "The user replayed your last line on their phone: say important things shorter and plainer."

private const val QUOTE_CHARS = 200
private val SPACE = Regex("""\s+""")
