package dev.hermeskotlin.core.entry3

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState

/**
 * A chat drawn small over other apps (R3-10-6 picture-in-picture, R3-28-3 the floating chat): its title, its last few
 * messages cut short and the reply streaming now, bounded so a long chat never makes the small window heavy. After
 * hermes-gadget/Talaria's PipChatActivity snapshot (Apache-2.0).
 */
data class Entry3MiniChat(
    val title: String?,
    val lines: List<Line>,
    val running: Boolean,
    /** Older messages are left out. */
    val hasMore: Boolean,
) {
    data class Line(val key: String, val mine: Boolean, val text: String, val streaming: Boolean = false)
}

/** [state] as the small window shows it: at most [maxLines] messages and [maxChars] characters, the newest kept. */
fun entry3MiniChat(state: ChatState, maxLines: Int = 6, maxChars: Int = 1_600): Entry3MiniChat {
    val spoken = state.messages.mapNotNull { m ->
        when (m) {
            is ChatMessage.User -> m.takeIf { !it.hidden && it.text.isNotBlank() }?.let { Entry3MiniChat.Line(it.key, true, it.text.trim()) }
            is ChatMessage.Assistant -> {
                val text = m.text.trim().ifEmpty { m.error?.trim().orEmpty() }
                if (text.isEmpty() && !m.streaming) null else Entry3MiniChat.Line(m.key, false, text, m.streaming)
            }
            else -> null
        }
    }
    val out = ArrayList<Entry3MiniChat.Line>()
    var budget = maxChars
    for (line in spoken.asReversed()) {
        if (out.size >= maxLines || budget <= 0) break
        // The newest keeps its end (where a streaming reply is), older ones their start; with more before it, the newest
        // leaves a third of the room for them, so the question it answers still shows.
        val room = if (out.isEmpty() && spoken.size > 1) maxChars * 2 / 3 else budget
        val text = when {
            line.text.length <= room -> line.text
            out.isEmpty() -> "…" + line.text.takeLast(room - 1)
            else -> line.text.take(room - 1) + "…"
        }
        out += line.copy(text = text)
        budget -= text.length
    }
    return Entry3MiniChat(state.title, out.asReversed(), state.running, hasMore = spoken.size > out.size)
}
