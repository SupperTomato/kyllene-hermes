package dev.hermeskotlin.ui.chat

/**
 * How a page outside the chat (Settings › Voice › Notes inbox) opens a prompt it put together in a new chat: App
 * registers [handler] while it's shown. The prompt goes into the new chat's composer to look over; nothing is sent
 * until the person taps Send.
 */
object Dictation3Nav {
    internal var handler: ((String) -> Unit)? = null

    /** Opens a new chat with [text] in its composer; false when nothing can (no app shown, a test). */
    fun runInNewChat(text: String): Boolean {
        val open = handler ?: return false
        if (text.isBlank()) return false
        open(text.trim())
        return true
    }
}
