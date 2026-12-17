package dev.hermeskotlin.ui

import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long a link's new chat may wait for its first message before its title is let go. */
private const val NEW_CHAT_LINK_TITLE_WAIT_MS = 30 * 60_000L

/** How long the link's new chat may take to open. */
private const val NEW_CHAT_LINK_OPEN_WAIT_MS = 30_000L

/**
 * Names the new chat a `hermes://new-chat?title=…` link is about to open [title], as its menu's Rename would: once the
 * chat is made on the gateway, by its first message. The chat is the next new one [host] opens after this call; if
 * another chat opens before it's made (the user moved on), or it isn't made in a while, nothing is renamed.
 */
internal fun CoroutineScope.nameNewChatFromLink(host: ChatHost, title: String) {
    // Taken now, before the link's chat opens: a new chat already open isn't the link's.
    val before = host.session.value
    launch {
        val chat = withTimeoutOrNull(NEW_CHAT_LINK_OPEN_WAIT_MS) {
            host.session.filterNotNull().first { it !== before && it.state.value.storedSessionId == null }
        } ?: return@launch
        if (newChatLinkMade(host, chat)) {
            try {
                chat.retitle(title)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The name is a nicety: the chat keeps the one Hermes gives it.
            }
        }
    }
}

/** Waits until [chat] is made on the gateway while it's still the open one: true then, false when it's left first. */
internal suspend fun newChatLinkMade(host: ChatHost, chat: ChatSession): Boolean =
    withTimeoutOrNull(NEW_CHAT_LINK_TITLE_WAIT_MS) {
        combine(host.session, chat.state) { open, state -> (open === chat) to (state.storedSessionId != null && state.hasConversation) }
            .first { (open, made) -> !open || made }
            .let { (open, made) -> open && made }
    } ?: false
