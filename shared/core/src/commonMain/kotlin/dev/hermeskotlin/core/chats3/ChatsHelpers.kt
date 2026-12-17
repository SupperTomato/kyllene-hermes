package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.gateway.GatewayUrl

/*
 * Small rules of the chats3 port: #tags in titles, the dashboard link, and when a pause starts a fresh chat.
 */

private val TAG = Regex("""(?<![\p{L}\p{N}_&/])#([\p{L}\p{N}_][\p{L}\p{N}_\-]{0,31})""")

/** The #tags written in [title], lower-cased, in order, each once. A `#` inside a word or a URL isn't one. */
fun chatTitleTags(title: String?): List<String> =
    title?.let { TAG.findAll(it).map { m -> m.groupValues[1].lowercase() }.distinct().toList() }.orEmpty()

/** [title] without its #tags, for a row that shows them as chips; the title itself when nothing else is left. */
fun titleWithoutTags(title: String): String = TAG.replace(title, "").replace(Regex("\\s{2,}"), " ").trim().ifEmpty { title }

/** Which of the palette's [count] colours a tag gets: the same tag always the same one. */
fun tagColourIndex(tag: String, count: Int): Int = if (count <= 0) 0 else ((tag.lowercase().hashCode() % count) + count) % count

/**
 * The web dashboard's page for [sessionId] on [gateway]: `/chat?resume=<id>` (web/src/pages/ChatPage.tsx reads
 * `resume`), with `profile` for a chat outside the dashboard's own profile.
 */
fun dashboardChatUrl(gateway: GatewayUrl, sessionId: String, profile: String? = null): String {
    val base = gateway.value.trimEnd('/')
    val query = buildString {
        append("resume=").append(urlComponent(sessionId))
        profile?.takeIf { it.isNotBlank() }?.let { append("&profile=").append(urlComponent(it)) }
    }
    return "$base/chat?$query"
}

private fun urlComponent(value: String): String = buildString {
    for (byte in value.encodeToByteArray()) {
        val c = byte.toInt().toChar()
        if (c.isLetterOrDigit() && c.code < 128 || c in "-._~") append(c)
        else append('%').append(((byte.toInt() and 0xFF) or 0x100).toString(16).substring(1).uppercase())
    }
}

/** When [state]'s chat last had something said in it, in epoch seconds: its newest dated message. */
fun lastActivityAt(state: ChatState): Double? = state.messages.asReversed().firstNotNullOfOrNull { message ->
    when (message) {
        is ChatMessage.User -> message.timestamp
        is ChatMessage.Assistant -> message.timestamp
        else -> null
    }
}

/**
 * Whether opening (or coming back to) a chat last active at [lastActiveSeconds] should start a fresh one instead, with
 * a pause of [minutes] set (0 is off) at [nowMillis]. A chat with a turn [running], or nothing said yet, stays.
 */
fun freshAfterPause(minutes: Int, lastActiveSeconds: Double?, nowMillis: Long, running: Boolean = false): Boolean {
    if (minutes <= 0 || running) return false
    val last = lastActiveSeconds?.takeIf { it > 0 } ?: return false
    return nowMillis - (last * 1000).toLong() >= minutes * 60_000L
}
