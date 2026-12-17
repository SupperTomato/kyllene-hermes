package dev.hermeskotlin.core.chat

import kotlin.math.abs
import kotlin.math.round

/** What this device timed of a turn it watched: start to end, first token to end, and the wait for the first token. */
data class ReplyTiming(val seconds: Double? = null, val generationSeconds: Double? = null, val firstTokenSeconds: Double? = null)

/** A watched turn's timing, from when it started ([startedAt]), its first token and its end ([endedAt]), epoch seconds. */
internal fun replyTiming(startedAt: Double?, firstTokenAt: Double?, endedAt: Double?): ReplyTiming = ReplyTiming(
    seconds = startedAt?.let { start -> endedAt?.takeIf { it >= start }?.minus(start) },
    // Tokens a second count over the writing, not the wait before it.
    generationSeconds = firstTokenAt?.let { first -> endedAt?.takeIf { it >= first }?.minus(first) },
    firstTokenSeconds = if (startedAt != null && firstTokenAt != null && firstTokenAt >= startedAt) firstTokenAt - startedAt else null,
)

/** How long a stored turn took: from the prompt it answered to its last row, when both are dated. */
internal fun turnLength(promptAt: Double?, endedAt: Double?): Double? =
    if (promptAt != null && endedAt != null && endedAt > promptAt && promptAt > 0) endedAt - promptAt else null

/** How fast a reply came out: "42.1 tok/s"; null when the tokens or the seconds aren't known. */
fun tokenRate(output: Long, seconds: Double?): String? {
    if (seconds == null || seconds <= 0 || output <= 0) return null
    val rate = output / seconds
    return (if (rate >= 100) round(rate).toLong().toString() else tenths(rate)) + " tok/s"
}

/** How long something took: "14.5s", or "2m 03s" past a minute; null when unknown. */
fun elapsedLabel(seconds: Double?): String? {
    if (seconds == null || seconds < 0) return null
    if (seconds < 60) return tenths(seconds) + "s"
    val whole = seconds.toLong()
    return "${whole / 60}m ${(whole % 60).toString().padStart(2, '0')}s"
}

private fun tenths(value: Double): String {
    val scaled = round(value * 10).toLong()
    return "${scaled / 10}.${abs(scaled % 10)}"
}

/**
 * The stored replies, given what this device timed of the same turns while it watched them ([shown]): a reply read
 * back keeps its tokens, speed and wait, which the transcript doesn't store. Matched by the row the turn was saved as.
 */
internal fun List<ChatMessage>.keepWatchedTimings(shown: List<ChatMessage>): List<ChatMessage> {
    val watched = shown.filterIsInstance<ChatMessage.Assistant>()
        .filter { it.reactionRowId != null && (it.usage != null || it.generationSeconds != null || it.firstTokenSeconds != null) }
        .associateBy { it.reactionRowId }
    if (watched.isEmpty()) return this
    return map { message ->
        val live = (message as? ChatMessage.Assistant)?.reactionRowId?.let(watched::get) ?: return@map message
        message as ChatMessage.Assistant
        message.copy(
            usage = message.usage ?: live.usage,
            seconds = live.seconds ?: message.seconds,
            generationSeconds = message.generationSeconds ?: live.generationSeconds,
            firstTokenSeconds = message.firstTokenSeconds ?: live.firstTokenSeconds,
        )
    }
}

/** One finished turn as the gateway's turn-stats plugin kept it: its counters and how long it ran. */
data class TurnStat(
    /** When the turn ended, on the gateway's clock (epoch seconds). */
    val endedAt: Double,
    val input: Long,
    val output: Long,
    val reasoning: Long = 0,
    val calls: Long = 0,
    val seconds: Double = 0.0,
    val settled: Boolean = true,
) {
    val usage: TurnUsage? get() = TurnUsage(input, output, reasoning, calls).takeIf { it.any && settled }
}

/** The turn that ended at [endedAt]: none when the nearest is further than [slack] seconds away. */
fun List<TurnStat>.at(endedAt: Double, slack: Double = TURN_STAT_SLACK_SECONDS): TurnStat? =
    minByOrNull { abs(it.endedAt - endedAt) }?.takeIf { abs(it.endedAt - endedAt) <= slack }

/** The reply row's time is a second or two after the event that closed the turn. */
const val TURN_STAT_SLACK_SECONDS = 5.0

/** Stored replies given what the turn-stats plugin kept of their turns; what this device timed itself wins. */
internal fun List<ChatMessage>.withTurnStats(stats: List<TurnStat>): List<ChatMessage> {
    if (stats.isEmpty()) return this
    return map { message ->
        if (message !is ChatMessage.Assistant) return@map message
        val stat = message.timestamp?.let { stats.at(it) } ?: return@map message
        val length = stat.seconds.takeIf { it > 0 }
        message.copy(
            usage = message.usage ?: stat.usage,
            seconds = message.seconds ?: length,
            generationSeconds = message.generationSeconds ?: length,
        )
    }
}
