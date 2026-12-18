package dev.hermeskotlin.ui.chatextras4

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.ui.chat.SuggestedReply

/**
 * Hermes's own next-prompt suggestion (`prompt.suggestion`, Hermes v1.0.7 and later) shown in the chip over the
 * composer that the Next Prompt plugin's suggestion uses (Settings › Suggested replies). Hermes's comes first when
 * both have one. A tap only fills an empty composer; nothing is ever sent by it.
 */
object PromptSuggestion4 {
    /** Hermes's suggestion for [state] as the chip shows it, or null. */
    fun offered(state: ChatState): SuggestedReply? {
        val text = runCatching {
            state.promptSuggestion.offered(hasDraft = false, busy = state.running, blocked = state.inputRequests.isNotEmpty())
        }.getOrNull() ?: return null
        return SuggestedReply(state.storedSessionId.orEmpty(), text)
    }

    /** What the chip shows: Hermes's suggestion while [enabled], else the plugin's [plugin]. */
    fun shown(state: ChatState, plugin: SuggestedReply?, enabled: Boolean): SuggestedReply? =
        offered(state).takeIf { enabled } ?: plugin

    /**
     * Puts Hermes's suggestion into the composer when [reply] is it and the composer is empty; true when [reply] was
     * Hermes's (used or not), so the plugin's handling is skipped.
     */
    fun use(chat: ChatSession?, composer: TextFieldState, reply: SuggestedReply): Boolean {
        val chat = chat ?: return false
        if (offered(chat.state.value) != reply) return false
        if (composer.text.isEmpty()) {
            composer.setTextAndPlaceCursorAtEnd(reply.text)
            // Used: it doesn't come back over the composer if the draft is cleared again.
            chat.dismissPromptSuggestion()
        }
        return true
    }

    /** Closes Hermes's suggestion when it's the one showing; true when it was. */
    fun dismiss(chat: ChatSession?): Boolean {
        val chat = chat ?: return false
        if (offered(chat.state.value) == null) return false
        chat.dismissPromptSuggestion()
        return true
    }
}
