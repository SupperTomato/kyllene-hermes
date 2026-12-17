package dev.hermeskotlin.core.entry3

import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.sessions.SessionSummary

/**
 * Pinned and recent chats as launcher and direct-share shortcuts (R3-4-11, R3-15-13), after conduit-android's
 * ChatShortcutIndexer (MIT) and iris's SessionShortcuts (Apache-2.0): pinned first, then the most recent, each keyed
 * by the gateway and profile it lives in, so a shortcut left from another gateway or profile opens a new chat instead.
 * None while App lock is on, so no chat title shows outside the app.
 */
data class Entry3ChatShortcut(
    /** The shortcut's id: [PREFIX], a short key for the gateway and profile, and the chat's id. */
    val id: String,
    val sessionId: String,
    val title: String,
    val pinned: Boolean,
    val rank: Int,
)

object Entry3ChatShortcuts {
    const val PREFIX = "ea3chat:"

    /** The chats to publish for [chats] on [gateway] and [profile]: up to [max], none when [locked] or not [on]. */
    fun pick(chats: List<SessionSummary>, gateway: String, profile: String?, max: Int, on: Boolean, locked: Boolean): List<Entry3ChatShortcut> {
        if (!on || locked || max <= 0) return emptyList()
        val scope = scopeKey(gateway, profile)
        val live = chats.filter { !it.archived && it.parentSessionId == null }
        val pinned = live.filter { it.pinned }.sortedByDescending { it.lastActive ?: it.startedAt ?: 0.0 }
        val recent = live.filter { !it.pinned }.sortedByDescending { it.lastActive ?: it.startedAt ?: 0.0 }
        return (pinned + recent).distinctBy { it.id }.take(max).mapIndexed { i, chat ->
            Entry3ChatShortcut(
                id = PREFIX + scope + ":" + chat.id,
                sessionId = chat.id,
                title = chat.title?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_TITLE) ?: chat.preview?.trim()?.take(MAX_TITLE)?.takeIf { it.isNotEmpty() } ?: "Chat",
                pinned = chat.pinned,
                rank = BASE_RANK + i,
            )
        }
    }

    /** A short, stable key for a gateway and profile, so ids stay short and say nothing of the address. */
    fun scopeKey(gateway: String, profile: String?): String {
        var h = 1125899906842597L
        for (c in gateway + "#" + (profile ?: "")) h = 31 * h + c.code
        return (h ushr 1).toString(36).take(8)
    }

    /** What a tapped or shared-to chat shortcut [id] names: its scope key and chat, or null when it isn't one. */
    fun parse(id: String?): Pair<String, String>? {
        val rest = id?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX) ?: return null
        val scope = rest.substringBefore(':', "")
        val chat = rest.substringAfter(':', "")
        return if (scope.isEmpty() || chat.isEmpty()) null else scope to chat
    }

    /** Whether the chat a shortcut named lives where the app is now; else it opens a new chat. */
    fun sameScope(scope: String, gateway: String?, profile: String?): Boolean = gateway != null && scope == scopeKey(gateway, profile)

    private const val MAX_TITLE = 40

    /** Below the call (0) and the bots (1…). */
    private const val BASE_RANK = 10
}

/**
 * One bot on the status widget (R3-27-5): its name and what it's doing, as the roster says (working within the last two
 * minutes) and the open chats' requests (waiting on the user). After hermes-os-android's wall widget (no licence:
 * reimplemented, without its server plugin).
 */
data class Entry3BotRow(val name: String, val label: String, val state: State) {
    enum class State { NeedsYou, Working, Idle }
}

/** The rows for [bots] (hidden ones left out), the ones needing the user first, then working, then the rest, at most [max]. */
fun entry3BotRows(bots: List<Bot>, waitingChats: Set<String>, nowSeconds: Double, max: Int = 6): List<Entry3BotRow> =
    bots.filter { !it.meta.hidden }
        .map { bot ->
            val chats = listOfNotNull(bot.canonicalSession?.id, bot.canonicalSession?.openId, bot.workerSession?.id, bot.workerSession?.openId, bot.lastSession?.id)
            val state = when {
                chats.any { it in waitingChats } -> Entry3BotRow.State.NeedsYou
                bot.isWorking(nowSeconds) -> Entry3BotRow.State.Working
                else -> Entry3BotRow.State.Idle
            }
            Entry3BotRow(bot.name, bot.label, state)
        }
        .sortedBy { it.state.ordinal }
        .take(max)
