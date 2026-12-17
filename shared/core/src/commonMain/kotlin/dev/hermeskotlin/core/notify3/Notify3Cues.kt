package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.TurnOutcome
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** What a turn just did, felt as a buzz (and, for [Finished], heard as the reply-finished sound). */
enum class Notify3Cue { Started, ToolStarted, ToolDone, ToolFailed, Finished, Failed, NeedsYou }

/** Plays the cues: a short tone and a vibration pattern. The phone's and the desktop's own. */
interface Notify3CuePlayer {
    fun tone(tone: Notify3Tone)
    fun buzz(cue: Notify3Cue)
}

/**
 * The cues between two states of the open chat, oldest first: a turn starting, each tool starting and ending (failed
 * or not), the turn ending (fine, or with an error), and the agent starting to wait on the user. An interrupted turn
 * says nothing: the user stopped it.
 */
fun notify3Cues(before: ChatState?, after: ChatState): List<Notify3Cue> {
    before ?: return emptyList()
    // Another chat opened in its place: nothing happened in a turn.
    if (before.storedSessionId != after.storedSessionId) return emptyList()
    val cues = mutableListOf<Notify3Cue>()
    if (!before.running && after.running) cues += Notify3Cue.Started
    // Only in a turn seen running: a chat's history loading isn't its tools starting.
    val beforeTools = before.toolStates()
    if (before.running || after.running) for ((id, now) in after.toolStates()) {
        val known = id in beforeTools
        if (!known) cues += Notify3Cue.ToolStarted
        // Ended now: it was running before, or it started and ended between two looks.
        if (now != null && (!known || beforeTools[id] == null)) cues += if (now) Notify3Cue.ToolDone else Notify3Cue.ToolFailed
    }
    if (before.inputRequests.isEmpty() && after.inputRequests.isNotEmpty()) cues += Notify3Cue.NeedsYou
    if (before.running && !after.running) {
        when ((after.messages.lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant)?.outcome) {
            TurnOutcome.Error -> cues += Notify3Cue.Failed
            TurnOutcome.Interrupted -> Unit
            else -> cues += Notify3Cue.Finished
        }
    }
    return cues
}

/** Each tool of the last reply by id: null while it runs, true when it ended well, false when it failed. */
private fun ChatState.toolStates(): Map<String, Boolean?> {
    val reply = messages.lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant ?: return emptyMap()
    return reply.tools.associate { tool -> tool.id to (if (tool.running) null else !tool.failed) }
}

/**
 * Keeps cues calm: at most one tone per chat every [toneGapMs] (a reply that ends twice in a row is told once), and
 * buzzes at least [buzzGapMs] apart, except the ones that matter (a failure, the end, needing the user).
 */
class Notify3CueLimiter(private val toneGapMs: Long = 2_000, private val buzzGapMs: Long = 700) {
    private val lastTone = mutableMapOf<String, Long>()
    private var lastBuzz = Long.MIN_VALUE / 2

    fun tone(chat: String, nowMillis: Long): Boolean {
        val last = lastTone[chat]
        if (last != null && nowMillis - last < toneGapMs) return false
        lastTone[chat] = nowMillis
        if (lastTone.size > 32) lastTone.remove(lastTone.keys.first())
        return true
    }

    fun buzz(cue: Notify3Cue, nowMillis: Long): Boolean {
        val important = cue == Notify3Cue.Failed || cue == Notify3Cue.Finished || cue == Notify3Cue.NeedsYou || cue == Notify3Cue.ToolFailed
        if (!important && nowMillis - lastBuzz < buzzGapMs) return false
        lastBuzz = nowMillis
        return true
    }
}

/** Each cue's vibration: alternating off and on times in ms, starting with an off time, as Android's patterns go. */
fun notify3BuzzPattern(cue: Notify3Cue): LongArray = when (cue) {
    Notify3Cue.Started -> longArrayOf(0, 18)
    Notify3Cue.ToolStarted -> longArrayOf(0, 10)
    Notify3Cue.ToolDone -> longArrayOf(0, 10, 60, 10)
    Notify3Cue.ToolFailed -> longArrayOf(0, 40, 80, 40)
    Notify3Cue.Finished -> longArrayOf(0, 25, 90, 45)
    Notify3Cue.Failed -> longArrayOf(0, 90, 70, 90, 70, 90)
    Notify3Cue.NeedsYou -> longArrayOf(0, 60, 120, 60)
}

/**
 * [tone] as 16-bit mono PCM at [sampleRate]: two or three short notes with a soft attack and a decaying tail, made
 * here so no sound file ships. About a third of a second, kept quiet ([level] of full scale).
 */
fun notify3ToneSamples(tone: Notify3Tone, sampleRate: Int = 44_100, level: Double = 0.35): ShortArray {
    val notes: List<Pair<Double, Double>> = when (tone) {
        // Two rising notes (E6, A6).
        Notify3Tone.Chime -> listOf(1318.5 to 0.14, 1760.0 to 0.22)
        // One bright note.
        Notify3Tone.Ding -> listOf(1568.0 to 0.28)
        // A low short blip then a higher one.
        Notify3Tone.Pop -> listOf(660.0 to 0.06, 990.0 to 0.09)
    }
    val total = notes.sumOf { (it.second * sampleRate).toInt() }
    val out = ShortArray(total)
    var at = 0
    for ((freq, seconds) in notes) {
        val n = (seconds * sampleRate).toInt()
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val attack = (i / (0.005 * sampleRate)).coerceAtMost(1.0)
            val envelope = attack * exp(-t * 9.0)
            val sample = sin(2 * PI * freq * t) * envelope * level
            out[at + i] = (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        at += n
    }
    return out
}
