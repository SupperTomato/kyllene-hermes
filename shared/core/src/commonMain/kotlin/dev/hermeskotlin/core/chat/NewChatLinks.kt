package dev.hermeskotlin.core.chat

/**
 * `hermes://new-chat?text=…&profile=…&title=…&send=0|1` (after Hermes Conduit's `conduit://new` link): another app, a
 * widget, an NFC tag or an automation opens a new chat with text ready. The text waits in the composer; `send=1` shows
 * it first and sends it only once the user says so. Every part is optional.
 */
object NewChatLinks {
    /** Longest text a link carries; the rest is cut off, as a share's is. */
    const val MAX_TEXT = 20_000

    /** Longest title kept. */
    const val MAX_TITLE = 80

    /** Longest text a link may send after asking: the dialog shows it whole. Longer text waits in the composer. */
    const val MAX_CONFIRMED = 2_000

    /** Longest profile name a link may name. */
    private const val MAX_PROFILE = 128

    /**
     * The link [query] (the part after `?`, not decoded) asks for: [AppLink.NewChat] with nothing in it, else
     * [AppLink.NewChatWith]. Null when it names a profile that isn't a plain name, which only a made-up link would.
     */
    fun parse(query: String): AppLink? {
        val values = query.split('&').filter { it.isNotEmpty() }.mapNotNull { pair ->
            val name = AppLink.percentDecode(pair.substringBefore('='))
            if (pair.contains('=')) name to AppLink.percentDecode(pair.substringAfter('=')) else null
        }
        // The first of each, as the links read elsewhere take it.
        fun value(name: String) = values.firstOrNull { it.first == name }?.second
        val text = value("text").orEmpty().let { if (it.isBlank()) "" else it.take(MAX_TEXT) }
        val profile = cleaned(value("profile"))
        if (profile != null && !isPlainName(profile)) return null
        val title = cleaned(value("title"))?.take(MAX_TITLE)
        val send = value("send")?.trim()?.lowercase().let { it == "1" || it == "true" }
        if (text.isEmpty() && profile == null && title == null) return AppLink.NewChat
        return AppLink.NewChatWith(text, profile, title, send)
    }

    /** Whether [link]'s text is sent once the user agrees: it asks to, has text, and is short enough to show whole. */
    fun asksToSend(link: AppLink.NewChatWith): Boolean = link.send && link.text.isNotBlank() && link.text.trim().length <= MAX_CONFIRMED

    private fun cleaned(value: String?): String? =
        value?.replace('\n', ' ')?.replace('\r', ' ')?.trim()?.takeIf { it.isNotEmpty() }

    private fun isPlainName(value: String) =
        value.length <= MAX_PROFILE && value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "_-.:" }
}
