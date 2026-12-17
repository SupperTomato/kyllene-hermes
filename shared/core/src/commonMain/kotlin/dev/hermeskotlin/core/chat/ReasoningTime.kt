package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.JsonObject

/*
 * How long each block of a reply's reasoning took, for its "Thought for 12s" heading, as Hermes Desktop shows it: from
 * the block's first reasoning token to the next thing the turn did (text, a tool, its end). Only watched turns have
 * it; a reply read back from the transcript has no timing, and its reasoning keeps the plain heading.
 */

/** A reasoning block that began at character [at] of the reply's reasoning and took [seconds]. */
data class ReasoningSpan(val at: Int, val seconds: Double)

/** The reasoning block being written now: in reply [replyKey], from character [at], since [startedAt] (epoch seconds). */
data class OpenReasoning(val replyKey: String, val at: Int, val startedAt: Double)

/**
 * Times the reasoning blocks of the live reply from each event as it lands (already folded in by [reduce]): reasoning
 * opens a block, the next text, tool or end closes it on that reply. Events without a receipt time leave it alone.
 */
internal fun ChatState.withReasoningTime(type: String, payload: JsonObject?, now: Double?): ChatState {
    if (now == null) return this
    return when (type) {
        "reasoning.delta", "reasoning.available" -> {
            if (openReasoning != null) return this
            val chunk = payload.string("text")?.takeIf { it.isNotEmpty() } ?: return this
            val reply = messages.lastOrNull { it is ChatMessage.Assistant && it.streaming } as? ChatMessage.Assistant ?: return this
            copy(openReasoning = OpenReasoning(reply.key, (reply.reasoning.length - chunk.length).coerceAtLeast(0), now))
        }
        "message.delta", "message.interim", "tool.start", "tool.generating", "message.complete" -> closeReasoning(now)
        // A block whose reply ended unseen isn't timed into the next turn.
        "message.start" -> openReasoning?.let { open ->
            if (messages.none { it is ChatMessage.Assistant && it.streaming && it.key == open.replyKey }) copy(openReasoning = null) else this
        } ?: this
        else -> this
    }
}

private fun ChatState.closeReasoning(now: Double): ChatState {
    val open = openReasoning ?: return this
    val seconds = (now - open.startedAt).coerceAtLeast(0.0)
    return copy(
        openReasoning = null,
        messages = messages.map {
            if (it is ChatMessage.Assistant && it.key == open.replyKey && it.reasoningSpans.none { span -> span.at == open.at }) {
                it.copy(reasoningSpans = it.reasoningSpans + ReasoningSpan(open.at, seconds))
            } else {
                it
            }
        },
    )
}

/** How long the reasoning from character [from] to [to] of this reply took, summed over its blocks; null when untimed. */
fun ChatMessage.Assistant.thoughtSeconds(from: Int = 0, to: Int = Int.MAX_VALUE): Double? =
    reasoningSpans.filter { it.at in from until to }.takeIf { it.isNotEmpty() }?.sumOf { it.seconds }
