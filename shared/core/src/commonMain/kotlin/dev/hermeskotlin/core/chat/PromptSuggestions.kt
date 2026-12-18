package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The next prompt Hermes suggests after a finished turn, from its `prompt.suggestion {text, turn_id}` event
 * (Hermes v1.0.7, NousResearch/hermes-agent PR 169338; `display.prompt_suggestions` on the gateway, on by default).
 * The gateway publishes one only while the session is still idle on that turn, but a replayed or reordered stream
 * (a reconnect, another emitter) must never show a suggestion for an older turn, so this keeps Hermes's own client
 * rule (apps/shared/src/prompt-suggestion.ts): a suggestion counts only for the newest `message.start`'s `turn_id`,
 * and only once that turn's `message.complete` came. Taking it only fills the composer; nothing is sent for the user.
 */
data class PromptSuggestionTrack(
    /** The newest `message.start`'s turn id; null before any, or when it carried none (then nothing is offered). */
    val turnId: String? = null,
    /** That turn's `message.complete` arrived. */
    val turnDone: Boolean = false,
    /** The suggestion for [turnId], once it arrived. */
    val text: String? = null,
    /** Closed by the user: the next turn's suggestion shows again. */
    val dismissed: Boolean = false,
) {
    /** The track after one event of the session's stream; other event types leave it as it is. */
    fun track(type: String, payload: JsonObject?): PromptSuggestionTrack = when (type) {
        "message.start" -> PromptSuggestionTrack(turnId = payload.text("turn_id"))
        "message.complete" -> if (turnDone) this else copy(turnDone = true)
        "prompt.suggestion" -> {
            val said = payload.text("text")?.trim()
            if (said.isNullOrEmpty() || turnId == null || payload.text("turn_id") != turnId || !turnDone) this
            else copy(text = said.take(MAX_CHARS), dismissed = false)
        }
        else -> this
    }

    /** Hidden until the next turn brings a new one. */
    fun dismiss(): PromptSuggestionTrack = if (text == null || dismissed) this else copy(dismissed = true)

    /** What to show over the composer now, or null: never over a draft, while the agent works or a question waits. */
    fun offered(hasDraft: Boolean, busy: Boolean, blocked: Boolean): String? =
        text.takeUnless { it == null || dismissed || !turnDone || hasDraft || busy || blocked }

    companion object {
        /** A suggestion is one message; anything longer is cut, so a stray essay can't fill the screen. */
        const val MAX_CHARS = 2_000

        private fun JsonObject?.text(key: String): String? =
            (this?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }
    }
}

/** Folds [type] into the chat's suggestion; a malformed payload leaves it as it was. */
internal fun ChatState.withPromptSuggestion(type: String, payload: JsonObject?): ChatState {
    if (type != "message.start" && type != "message.complete" && type != "prompt.suggestion") return this
    val next = runCatching { promptSuggestion.track(type, payload) }.getOrDefault(promptSuggestion)
    return if (next == promptSuggestion) this else copy(promptSuggestion = next)
}
