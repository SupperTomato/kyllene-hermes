package dev.hermeskotlin.ui.replycards

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.chat.ChatMessage

/**
 * What reply-cards adds under a reply, called once from AssistantReply: the files its turn changed, its video links as
 * cards, and (on the newest reply) the answers it offers as reply choices and the chat's pull request.
 */
@Composable
internal fun ReplyCardsUnderReply(message: ChatMessage.Assistant, text: String, last: Boolean) {
    FilesChangedCard(message)
    VideoCards(message, text)
    ReplyChoicesRow(message, last)
    // The chat's pull request, under its newest reply only.
    PullRequestCard(last && !message.streaming)
}
