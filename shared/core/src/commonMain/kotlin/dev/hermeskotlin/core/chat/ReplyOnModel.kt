package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.models.ModelOption
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What asking the question a reply answered of another model needs: the chat before that question, as `role` and
 * text rows for a hidden session's history (the newest [maxRows], within [maxChars]), and the question itself.
 * Null when the reply has no question before it.
 */
fun ChatState.compareSeed(replyKey: String, maxRows: Int = 40, maxChars: Int = 60_000): Pair<List<Pair<String, String>>, String>? {
    val index = messages.indexOfFirst { it.key == replyKey }
    if (index < 0 || messages[index] !is ChatMessage.Assistant) return null
    val promptIndex = (index - 1 downTo 0).firstOrNull { messages[it] is ChatMessage.User && !(messages[it] as ChatMessage.User).hidden }
        ?: return null
    val prompt = messages[promptIndex] as ChatMessage.User
    val question = (prompt.sentText ?: prompt.text).trim().takeIf { it.isNotEmpty() } ?: return null
    val rows = messages.subList(0, promptIndex).mapNotNull { message ->
        when (message) {
            is ChatMessage.User -> message.text.takeIf { !message.hidden && it.isNotBlank() }?.let { "user" to it }
            is ChatMessage.Assistant -> message.text.takeIf { it.isNotBlank() }?.let { "assistant" to it }
            else -> null
        }
    }.takeLast(maxRows)
    // Newest first within the budget, then back in order.
    var budget = maxChars
    val kept = rows.asReversed().takeWhile { (_, text) -> (budget - text.length).also { budget = it } >= 0 }.asReversed()
    return kept to question
}

/** How a retry on another model went. */
sealed interface ReplyRetry {
    data object Done : ReplyRetry

    /** The gateway wants a yes for an expensive model first: ask, then retry with `confirm`. */
    data class NeedsConfirmation(val message: String) : ReplyRetry

    /** It couldn't be done: the chat is busy, the reply can't be regenerated, or the switch or send failed. */
    data object NotDone : ReplyRetry
}

/**
 * Runs the turn that wrote [replyKey] again on [pick] only: switches the chat to it, regenerates, waits for the turn's
 * end, and switches back to the chat's own model, so the chat keeps it. It's a real turn: call it from a tap.
 */
suspend fun ChatSession.retryReplyOn(replyKey: String, pick: ModelOption, confirm: Boolean = false, turnTimeoutMs: Long = RETRY_TURN_TIMEOUT_MS): ReplyRetry {
    val before = state.value
    if (before.running) return ReplyRetry.NotDone
    val prompt = before.regenerateTarget(replyKey) ?: return ReplyRetry.NotDone
    val text = prompt.sentText ?: return ReplyRetry.NotDone
    val ownModel = before.model
    val ownProvider = before.provider
    when (val switched = setModel(pick.id, pick.provider, confirm)) {
        is ModelSwitch.NeedsConfirmation -> return ReplyRetry.NeedsConfirmation(switched.message)
        ModelSwitch.Done -> Unit
        else -> return ReplyRetry.NotDone
    }
    try {
        if (rewind(prompt.key, text) == SendOutcome.NotSent) return ReplyRetry.NotDone
        withTimeoutOrNull(RETRY_START_TIMEOUT_MS) { state.first { it.running } }
        withTimeoutOrNull(turnTimeoutMs) { state.first { !it.running } }
    } finally {
        // Back to the chat's own model, whatever came of the turn.
        if (ownModel != null && ownProvider != null && (ownModel != pick.id || ownProvider != pick.provider)) {
            setModel(ownModel, ownProvider, confirm = true)
        }
    }
    return ReplyRetry.Done
}

internal const val RETRY_START_TIMEOUT_MS = 15_000L
const val RETRY_TURN_TIMEOUT_MS = 20 * 60_000L
