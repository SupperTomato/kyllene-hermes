package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.ui.chat.ChatActions

/**
 * What the cards in a chat's replies may do there: send a prompt (a paid turn, only ever on a tap), put text in the
 * composer, and know whether the agent's own question card is open. Null outside a chat (rooms, previews, pictures of a
 * reply), where the cards draw but offer nothing that sends.
 */
@Immutable
internal class ReplyCardsHost(
    /** Sends [String] as the user's next message; null while it can't (not connected). */
    val send: ((String) -> Unit)?,
    /** Puts text in the composer, replacing what's there, for the user to look over and send. */
    val compose: (String) -> Unit,
    /** The agent asked a question of its own (clarify), whose card is open: reply choices stay out of its way. */
    val questionOpen: Boolean,
    /** A turn is running: what the last reply offered is no longer the last word. */
    val running: Boolean,
    /** The chat's stored id, for what's read per chat (the pull-request card). */
    val sessionId: String?,
    /** The chat's messages, newest last (the task flow reads them). */
    val messages: List<ChatMessage>,
    /** The folder the agent works in on the gateway (`session.info` cwd), for the pull-request card. */
    val workingFolder: String? = null,
)

internal val LocalReplyCardsHost = compositionLocalOf<ReplyCardsHost?> { null }

/** The host for ChatView's [state] and [actions], provided around its messages. */
@Composable
internal fun rememberReplyCardsHost(actions: ChatActions, state: ChatState, connected: Boolean): ReplyCardsHost {
    val questionOpen = state.inputRequests.isNotEmpty()
    return remember(actions, connected, questionOpen, state.running, state.storedSessionId, state.messages, state.workingFolder) {
        ReplyCardsHost(
            send = if (connected) { text -> actions.sendPrompt(text) } else null,
            compose = { text -> actions.composer.setTextAndPlaceCursorAtEnd(text) },
            questionOpen = questionOpen,
            running = state.running,
            sessionId = state.storedSessionId,
            messages = state.messages,
            workingFolder = state.workingFolder,
        )
    }
}
