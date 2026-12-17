package dev.hermeskotlin.core.chat

/** What a bot started using: its browser (`browser_*` tools) or the computer's screen (`computer_use`). */
enum class ScreenUseKind { Browser, Screen }

/** The kind of screen use a tool named [toolName] is, or null for any other tool. */
fun screenUseKind(toolName: String?): ScreenUseKind? = when {
    toolName == null -> null
    toolName.startsWith("browser_") -> ScreenUseKind.Browser
    toolName.startsWith("computer_use") -> ScreenUseKind.Screen
    else -> null
}

/** One "<bot> is using its browser / screen" notice: [bot] is the chat's profile, null for the launch profile. */
data class ScreenUseNotice(val bot: String?, val kind: ScreenUseKind, val toolId: String, val chat: String?)

/**
 * Turns an open chat's states into screen-use notices: one when a running `browser_*` or `computer_use` tool shows up
 * live, at most one per bot per [windowMs], and never for what was already in the chat when it was first seen (a
 * transcript loaded from history, or a chat opened mid-turn). After Hermes web's presence notices (reimplemented).
 */
class ScreenUseTracker(private val windowMs: Long = SCREEN_USE_WINDOW_MS) {
    private var chat: String? = null
    private var primed = false
    private val seen = HashSet<String>()
    private val lastByBot = HashMap<String, Long>()

    /** The notice [state] (of a chat in [bot]) brings at [now], if any. */
    fun next(state: ChatState, bot: String?, now: Long): ScreenUseNotice? {
        val key = state.storedSessionId
        if (!primed || key != chat) {
            // A chat seen for the first time: what it holds already is history.
            chat = key
            primed = true
            seen.clear()
            runningTools(state).forEach { seen += it.id }
            state.messages.forEach { message -> (message as? ChatMessage.Assistant)?.tools?.forEach { seen += it.id } }
            return null
        }
        var notice: ScreenUseNotice? = null
        for (tool in runningTools(state)) {
            if (!seen.add(tool.id)) continue
            val kind = screenUseKind(tool.name) ?: continue
            val owner = bot.orEmpty()
            val last = lastByBot[owner]
            if (last != null && now - last < windowMs) continue
            lastByBot[owner] = now
            notice = ScreenUseNotice(bot, kind, tool.id, key)
        }
        return notice
    }

    private fun runningTools(state: ChatState): List<ToolActivity> =
        state.messages.mapNotNull { it as? ChatMessage.Assistant }.flatMap { it.tools }.filter { it.running && !it.earlier }
}

/** How long one bot's notice holds off the next one (Hermes web's cooldown). */
const val SCREEN_USE_WINDOW_MS = 5 * 60_000L

/** How long the notice stays in the chat before it goes by itself. */
const val SCREEN_USE_SHOWN_MS = 8_000L
