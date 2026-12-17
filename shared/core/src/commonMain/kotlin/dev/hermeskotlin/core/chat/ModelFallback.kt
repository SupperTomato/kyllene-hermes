package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.JsonObject

/**
 * The live session [runtimeSessionId] is served by a fallback model ([model], when the gateway's line names it)
 * rather than its own. Set by Hermes's "Model fallback" line (`status.update` kind `fallback`); cleared by its
 * "Primary model restored" line, by a model the user picks, by a turn the session's own model served
 * (`message.complete` `usage.model`), and by a new live session: a mark under another runtime id no longer counts.
 */
data class ModelFallbackMark(val runtimeSessionId: String?, val model: String? = null)

/** The fallback serving the live session now, or null when its own model does (or the phone can't tell). */
val ChatState.activeModelFallback: ModelFallbackMark?
    get() = modelFallback?.takeIf { it.runtimeSessionId == runtimeSessionId }

/** One model that answered replies in this chat on this device, with how many, and whether as a fallback. */
data class AnsweringModel(val model: String, val replies: Int, val fallback: Boolean)

/**
 * The models that wrote this chat's replies watched live, most replies first. Only `message.complete`'s
 * `usage.model` names them: replies read back from the transcript carry no model, so they aren't counted.
 */
fun ChatState.answeringModels(): List<AnsweringModel> = messages
    .filterIsInstance<ChatMessage.Assistant>()
    .mapNotNull { reply -> reply.answeredBy?.let { it to reply.answeredByFallback } }
    .groupingBy { it }
    .eachCount()
    .map { (key, count) -> AnsweringModel(key.first, count, key.second) }
    .sortedWith(compareByDescending<AnsweringModel> { it.replies }.thenBy { it.model })

/**
 * Keeps Hermes's model lifecycle lines in the chat, after the `status.update` that carried them was put on the status
 * line: a fallback warning (and its mark), an ❌ error, and a ✅ restored line (which clears the mark). Other lines are
 * left to the status line, which the next update replaces.
 */
internal fun ChatState.withModelStatusLine(kind: String?, rawText: String?): ChatState {
    val text = rawText?.trim()?.takeIf { it.isNotEmpty() } ?: return this
    return when {
        kind == FALLBACK_KIND || FALLBACK_LINES.any { it in text } ->
            withModelNotice(text).copy(modelFallback = ModelFallbackMark(runtimeSessionId, fallbackModelIn(text)))
        kind != LIFECYCLE_KIND -> this
        text.startsWith(ERROR_MARK) -> withModelNotice(text)
        DONE_MARKS.any { text.startsWith(it) } ->
            withModelNotice(text).let { if (RESTORED_LINE in text) it.copy(modelFallback = null) else it }
        else -> this
    }
}

private fun ChatState.withModelNotice(text: String): ChatState {
    if (messages.lastOrNull().isLiveNotice(text)) return this
    return copy(messages = messages + ChatMessage.Notice("model-notice-$keySeq", text), keySeq = keySeq + 1)
}

/** "…; using gpt-x via openrouter." names the model that took over. */
internal fun fallbackModelIn(text: String): String? =
    USING_MODEL.find(text)?.groupValues?.get(1)?.trim()?.trimEnd('.', ',', ';')?.takeIf { it.isNotEmpty() }

/**
 * Labels the reply a `message.complete` sealed with the model that wrote it (`usage.model`, the agent's model when the
 * turn ended), and marks it when a fallback did. [before] is the state the completion was applied to. A turn the
 * session's own model served ends a fallback mark whose restored line never came.
 */
internal fun ChatState.withAnsweringModel(before: ChatState, payload: JsonObject?): ChatState {
    val served = (payload?.get("usage") as? JsonObject).string("model")?.trim()?.takeIf { it.isNotEmpty() } ?: return this
    val own = model?.takeIf { it.isNotBlank() }
    val fallback = activeModelFallback
    val byFallback = fallback != null && served != own
    val open = before.messages.indexOfLast { it is ChatMessage.Assistant && it.streaming }
    val key = (before.messages.getOrNull(open) as? ChatMessage.Assistant)?.key ?: "live-${before.keySeq}"
    val index = messages.indexOfLast { it is ChatMessage.Assistant && it.key == key }
    val labelled = if (index < 0) this else copy(
        messages = messages.toMutableList().apply {
            set(index, (get(index) as ChatMessage.Assistant).copy(answeredBy = served, answeredByFallback = byFallback))
        },
    )
    return if (fallback != null && own != null && served == own) labelled.copy(modelFallback = null) else labelled
}

private const val FALLBACK_KIND = "fallback"
private const val LIFECYCLE_KIND = "lifecycle"
private const val ERROR_MARK = "❌"
private val DONE_MARKS = listOf("✅", "✓")
private val FALLBACK_LINES = listOf("Model fallback", "Provider fallback")
private const val RESTORED_LINE = "Primary model restored"
private val USING_MODEL = Regex("""\busing\s+(\S+)(?:\s+via\b|[.;,]|$)""")
