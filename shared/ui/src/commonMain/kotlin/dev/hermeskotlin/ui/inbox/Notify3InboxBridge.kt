package dev.hermeskotlin.ui.inbox

import dev.hermeskotlin.core.inbox.InboxRun
import dev.hermeskotlin.core.inbox.InboxStore
import dev.hermeskotlin.core.notify3.Notify3GatewayInbox
import kotlinx.coroutines.CancellationException

/**
 * The gateway's own Inbox (Hermes 1.0, `inbox.list` / `inbox.read`) under the app's Inbox page: on a gateway that has
 * it, the page reads it instead of the herald-push plugin, so it fills on a stock Hermes, with the read state every
 * client shares. A run read here is a routine's finished chat: its report is the start the gateway keeps, and
 * Continue its chat opens the run as a chat of this app (the gateway makes it an ordinary chat on the first message).
 */
internal class Notify3InboxBridge(private val inbox: Notify3GatewayInbox) {
    /** The runs read from the gateway's Inbox, by key, with their chats: marking one read goes to the gateway too. */
    private var sessions: Map<String, String> = emptyMap()

    /** Whether the last look found the gateway's Inbox: the page then needs no plugin. */
    var active: Boolean = false
        private set

    /**
     * Reads the gateway's Inbox into [store] for [url]: its runs, and which are unread. False when the gateway has
     * none (an older Hermes), and the page falls back to herald-push; also when it's empty and [pluginOn] (herald-push
     * is set up), whose runs then show as before.
     */
    suspend fun load(store: InboxStore, url: String, pluginOn: Boolean = false): Boolean {
        val page = try {
            inbox.list(LIMIT)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (page == null || (page.items.isEmpty() && pluginOn)) {
            active = page != null && !pluginOn
            return false
        }
        val runs = page.items.map { it.asRun() }
        sessions = page.items.associate { it.asRun().key to it.sessionId }
        store.replace(url, runs, complete = true)
        store.notify3TakeReadState(url, runs, page.items.filter { it.unread }.mapTo(HashSet()) { it.asRun().key })
        active = true
        return true
    }

    /** Whether [run] came from the gateway's Inbox: read whole there is its chat, not a plugin's report. */
    fun owns(run: InboxRun): Boolean = run.key in sessions

    /** Tells the gateway [runs] were read (or one unread): every client sees it so. */
    suspend fun markRead(runs: List<InboxRun>, read: Boolean = true) {
        runs.mapNotNull { sessions[it.key] }.forEach { inbox.markRead(it, read) }
    }

    private companion object {
        const val LIMIT = 100
    }
}
