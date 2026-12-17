package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.replycards.MemoryRecall

/**
 * A `status.update` that reports a memory recall (`🧠 Provider — recalled 3 memories`) is kept on the reply being
 * written, so the count stays with that answer after the status line moves on. Display only: the line still shows as
 * the status, and nothing goes to the gateway. `message.start` comes before the recall, so the reply is open by then.
 */
internal fun ChatState.withMemoryRecall(text: String?): ChatState {
    val note = runCatching { MemoryRecall.note(text) }.getOrNull() ?: return this
    val index = messages.indexOfLast { it is ChatMessage.Assistant && it.streaming }
    if (index < 0) return this
    val reply = messages[index] as ChatMessage.Assistant
    if (reply.memoryRecall == note) return this
    return copy(messages = messages.toMutableList().apply { set(index, reply.copy(memoryRecall = note)) })
}
