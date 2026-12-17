package dev.hermeskotlin.core.composer3

import dev.hermeskotlin.core.chat.ChatMessage

/**
 * One line of a chat's outline: a prompt the user sent ([level] 0) or a Markdown heading inside a reply ([level] 1–6),
 * in message [index] of the transcript, starting [offset] characters into its text.
 */
data class Composer3OutlineEntry(
    val messageKey: String,
    val index: Int,
    val level: Int,
    val title: String,
    val offset: Int,
    /** How far into the message the entry starts, 0 to 1, to scroll near it. */
    val fraction: Float,
)

private val HEADING = Regex("^ {0,3}(#{1,6})[ \\t]+(.+?)[ \\t]*#*[ \\t]*$")
private val FENCE = Regex("^ {0,3}(```+|~~~+)")

/**
 * The chat's outline (p697/clawket's outline idea, written afresh): each prompt, and every ATX heading in the replies
 * outside code fences. Hidden prompts (reactions' follow-ups) are left out.
 */
fun composer3Outline(messages: List<ChatMessage>): List<Composer3OutlineEntry> {
    val out = ArrayList<Composer3OutlineEntry>()
    messages.forEachIndexed { index, message ->
        when (message) {
            is ChatMessage.User -> if (!message.hidden && message.text.isNotBlank()) {
                val first = message.text.lineSequence().map { it.trim().removePrefix(">").trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
                out += Composer3OutlineEntry(message.key, index, 0, first.take(100), 0, 0f)
            }
            is ChatMessage.Assistant -> out += replyHeadings(message.text).map { (level, title, offset) ->
                Composer3OutlineEntry(message.key, index, level, title, offset, if (message.text.isEmpty()) 0f else offset.toFloat() / message.text.length)
            }
            else -> Unit
        }
    }
    return out
}

/** The headings of a Markdown [text]: level, title (inline marks dropped), character offset. */
fun replyHeadings(text: String): List<Triple<Int, String, Int>> {
    val out = ArrayList<Triple<Int, String, Int>>()
    var fence: String? = null
    var offset = 0
    for (line in text.split('\n')) {
        val f = FENCE.find(line)?.groupValues?.get(1)
        if (f != null) {
            fence = when {
                fence == null -> f
                f.first() == fence.first() && f.length >= fence.length -> null
                else -> fence
            }
        } else if (fence == null) {
            HEADING.find(line)?.let { m ->
                val title = m.groupValues[2].replace(Regex("[*_`]"), "").trim()
                if (title.isNotEmpty()) out += Triple(m.groupValues[1].length, title, offset)
            }
        }
        offset += line.length + 1
    }
    return out
}

/** Whether the chat is long enough for an outline: 8 messages or more, or a reply with headings or of 3,000+ characters. */
fun composer3HasOutline(messages: List<ChatMessage>): Boolean =
    messages.count { it is ChatMessage.User || it is ChatMessage.Assistant } >= 8 ||
        messages.any { it is ChatMessage.Assistant && (it.text.length >= 3_000 || replyHeadings(it.text).isNotEmpty()) }

/** The entries whose title holds every word of [query]; a heading's prompt stays as its context. */
fun List<Composer3OutlineEntry>.filtered(query: String): List<Composer3OutlineEntry> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.isEmpty()) return this
    return filter { e -> words.all { it in e.title.lowercase() } }
}
