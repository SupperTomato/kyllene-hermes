package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** A prompt written while the gateway couldn't be reached, waiting to go to chat [storedSessionId] (null: a new one). */
@Serializable
data class OutboxEntry(
    val id: String,
    val gateway: String,
    val profile: String? = null,
    val storedSessionId: String? = null,
    val text: String,
    val createdAtMillis: Long,
)

/**
 * The offline outbox: a prompt sent while the gateway can't be reached waits here (kept across restarts) instead of
 * failing, and goes once the link is back, in the order written, through the chat's own send. Only a prompt that never
 * left the phone is queued, so a later send can't make a second copy: one whose delivery is in doubt stays with its
 * chat's delivery check, which never sends by itself.
 *
 * It goes when its chat is the one open (an open chat is where a send has its bubble and its checks): mostly the chat
 * it was written in, still open when the link returns. One left behind waits until its chat is opened again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OfflineOutbox(
    private val store: KeyValueStore,
    private val connection: GatewayConnection,
    private val host: ChatHost,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { getTimeMillis() },
) {
    private val lock = Mutex()
    private val _entries = MutableStateFlow<List<OutboxEntry>>(emptyList())
    private var loaded = false

    /** Everything waiting, oldest first. */
    val entries: StateFlow<List<OutboxEntry>> = _entries.asStateFlow()

    /** Whether [offer] takes prompts now: the setting is on and the link isn't up. */
    fun accepting(): Boolean =
        settings.settings.value?.offlineOutbox != false && connection.state.value !is ConnectionState.Connected

    /** What waits for [chat], oldest first. */
    fun waitingFor(chat: ChatSession): List<OutboxEntry> = _entries.value.filter { it.belongsTo(chat) }

    /**
     * Keeps [text] for [chat] when [accepting]; true when it was kept, so the caller doesn't send it. Attachments
     * aren't kept (they'd have to be uploaded first): a prompt with files is sent, or fails, as before.
     */
    suspend fun offer(chat: ChatSession, text: String): Boolean {
        if (text.isBlank() || !accepting()) return false
        val entry = OutboxEntry(
            id = "out-${clock()}-${_entries.value.size}",
            gateway = chat.gateway.value,
            profile = chat.profile,
            storedSessionId = chat.state.value.storedSessionId,
            text = text,
            createdAtMillis = clock(),
        )
        edit { it + entry }
        return true
    }

    /** Takes [id] out without sending it (the user cancelled it); its text comes back for the composer. */
    suspend fun withdraw(id: String): String? {
        val text = _entries.value.firstOrNull { it.id == id }?.text ?: return null
        edit { all -> all.filterNot { it.id == id } }
        return text
    }

    fun start() {
        scope.launch {
            lock.withLock { load() }
            // The open chat, while the link is up: what waits for it goes, one after another.
            combine(connection.state.map { it is ConnectionState.Connected }.distinctUntilChanged(), host.session) { up, chat -> chat.takeIf { up } }
                .flatMapLatest { chat ->
                    chat ?: return@flatMapLatest flowOf(null)
                    // Once its stored id is known (a reopened chat is attached first) and the list has something for it.
                    combine(chat.state.map { it.storedSessionId to it.historyLoaded }.distinctUntilChanged(), _entries) { _, all ->
                        chat.takeIf { all.any { it.belongsTo(chat) } }
                    }
                }
                // Not collectLatest: a send under way is never cut off by the list it changes.
                .collect { chat -> if (chat != null) deliver(chat) }
        }
    }

    private suspend fun deliver(chat: ChatSession) {
        // Taken once: a new chat gets its stored id from the first prompt, and the rest written there still go.
        for (entry in waitingFor(chat)) {
            if (connection.state.value !is ConnectionState.Connected) return
            val outcome = try {
                chat.submit(entry.text, emptyList(), queue = chat.state.value.running)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SendOutcome.NotSent
            }
            // Not sent: the link went again; it waits for the next time. Sent, or with its bubble to check: done here.
            if (outcome == SendOutcome.NotSent) return
            edit { all -> all.filterNot { it.id == entry.id } }
        }
    }

    private suspend fun edit(change: (List<OutboxEntry>) -> List<OutboxEntry>) = lock.withLock {
        load()
        val next = change(_entries.value)
        if (next == _entries.value) return@withLock
        if (next.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, next))
        _entries.value = next
    }

    private suspend fun load() {
        if (loaded) return
        loaded = true
        _entries.value = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()
    }

    private fun OutboxEntry.belongsTo(chat: ChatSession): Boolean =
        gateway == chat.gateway.value && profile == chat.profile && storedSessionId == chat.state.value.storedSessionId

    private companion object {
        const val KEY = "offline_outbox"
        val SERIALIZER = ListSerializer(OutboxEntry.serializer())
    }
}
