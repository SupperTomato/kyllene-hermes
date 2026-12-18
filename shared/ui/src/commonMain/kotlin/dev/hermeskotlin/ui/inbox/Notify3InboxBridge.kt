package dev.hermeskotlin.ui.inbox

import dev.hermeskotlin.core.inbox.InboxRun
import dev.hermeskotlin.core.inbox.InboxStore
import dev.hermeskotlin.core.notify3.Notify3GatewayInbox
import dev.hermeskotlin.core.push4.Push4ProfileInbox
import kotlinx.coroutines.CancellationException

/**
 * The gateway's own Inbox (Hermes 1.0, `inbox.list` / `inbox.read`) under the app's Inbox page: on a gateway that has
 * it, the page reads it instead of the herald-push plugin, so it fills on a stock Hermes, with the read state every
 * client shares. A run read here is a routine's finished chat: its report is the start the gateway keeps, and
 * Continue its chat opens the run as a chat of this app (the gateway makes it an ordinary chat on the first message).
 *
 * Every bot profile's Inbox is read ([Push4ProfileInbox], push4), each report under its own bot; [roster] names the
 * profiles (null: only the launch profile's, as before).
 */
internal class Notify3InboxBridge(
    private val inbox: Notify3GatewayInbox,
    roster: (suspend () -> List<String>?)? = null,
) {
    private val profiles = Push4ProfileInbox(inbox, roster ?: { null })

    /** The runs read from the gateway's Inbox, by key, with their profile and chat: marking one read goes there too. */
    private var sessions: Map<String, Pair<String?, String>> = emptyMap()

    /** Whether the last look found the gateway's Inbox: the page then needs no plugin. */
    var active: Boolean = false
        private set

    /** The profiles whose Inbox couldn't be read on the last look, with why; the others listed. */
    var profileErrors: Map<String, String> = emptyMap()
        private set

    /**
     * Reads the gateway's Inbox into [store] for [url]: its runs, and which are unread. False when the gateway has
     * none (an older Hermes), and the page falls back to herald-push; also when it's empty and [pluginOn] (herald-push
     * is set up), whose runs then show as before.
     */
    suspend fun load(store: InboxStore, url: String, pluginOn: Boolean = false): Boolean {
        val read = try {
            profiles.read(LIMIT)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (read == null || (read.runs.isEmpty() && read.errors.isEmpty() && pluginOn)) {
            active = read != null && !pluginOn
            profileErrors = emptyMap()
            return false
        }
        val runs = read.runs.map { it.run }
        sessions = sessions.filterKeys { key -> read.errors.keys.any { key.startsWith("$it/") } } +
            read.runs.associate { it.run.key to (it.profile to it.sessionId) }
        profileErrors = read.errors
        // A profile that couldn't be read keeps what was kept of it: it didn't say those reports are gone.
        val kept = if (read.errors.isEmpty() || store.bound != url) emptyList() else store.state.value.runs.filter { it.bot in read.errors }
        store.replace(url, (runs + kept).sortedByDescending { it.at }, complete = true)
        store.notify3TakeReadState(url, runs, read.runs.filter { it.unread }.mapTo(HashSet()) { it.run.key })
        active = true
        return true
    }

    /** Whether [run] came from the gateway's Inbox: read whole there is its chat, not a plugin's report. */
    fun owns(run: InboxRun): Boolean = run.key in sessions

    /** Tells the gateway [runs] were read (or one unread), in each run's own profile: every client sees it so. */
    suspend fun markRead(runs: List<InboxRun>, read: Boolean = true) {
        runs.mapNotNull { sessions[it.key] }.forEach { (profile, session) -> inbox.markRead(session, read, profile) }
    }

    private companion object {
        const val LIMIT = 100
    }
}
