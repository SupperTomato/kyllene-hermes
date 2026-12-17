package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** A chat kept as a tab: its gateway (address), profile (null: the launch one), stored id and title as last seen. */
@Serializable
data class ChatTab(val gateway: String, val profile: String? = null, val sessionId: String, val title: String? = null) {
    fun sameChat(other: ChatTab): Boolean = gateway == other.gateway && profile == other.profile && sessionId == other.sessionId
}

/**
 * The chats opened lately, as tabs above the chat, kept across restarts. Closing a tab only takes it off the strip:
 * the chat stays on the gateway.
 */
class OpenChatTabs(private val store: KeyValueStore) {
    private val mutex = Mutex()
    private var loaded = false
    private val _tabs = MutableStateFlow<List<ChatTab>>(emptyList())

    val tabs: StateFlow<List<ChatTab>> = _tabs.asStateFlow()

    suspend fun load() {
        mutex.withLock { stored() }
    }

    /** [tab] was opened: added at the end, or its title brought up to date where it's already a tab. */
    suspend fun opened(tab: ChatTab) = edit { withOpenedTab(it, tab) }

    suspend fun close(tab: ChatTab) = edit { list -> list.filterNot { it.sameChat(tab) } }

    /** Moves [tab] to [index] among the tabs. */
    suspend fun move(tab: ChatTab, index: Int) = edit { movedTab(it, tab, index) }

    /** Drops tabs of [sessionId] (the chat was deleted). */
    suspend fun forget(gateway: String, sessionId: String) = edit { list -> list.filterNot { it.gateway == gateway && it.sessionId == sessionId } }

    private suspend fun edit(change: (List<ChatTab>) -> List<ChatTab>) = mutex.withLock {
        val before = stored()
        val after = change(before)
        if (after == before) return@withLock
        if (after.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, after))
        _tabs.value = after
    }

    private suspend fun stored(): List<ChatTab> {
        if (loaded) return _tabs.value
        val list = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()
        loaded = true
        _tabs.value = list
        return list
    }

    companion object {
        /** The most tabs kept; opening another lets the oldest go. */
        const val MAX_TABS = 12
        private const val KEY = "chats3.open_tabs.v1"
        private val SERIALIZER = ListSerializer(ChatTab.serializer())
    }
}

/** [tabs] after [tab] was opened: its title refreshed in place, or it added at the end (the oldest let go past the cap). */
fun withOpenedTab(tabs: List<ChatTab>, tab: ChatTab): List<ChatTab> {
    val at = tabs.indexOfFirst { it.sameChat(tab) }
    if (at >= 0) return if (tab.title == null || tabs[at].title == tab.title) tabs else tabs.toMutableList().also { it[at] = tab }
    return (tabs + tab).takeLast(OpenChatTabs.MAX_TABS)
}

/** [tabs] with [tab] moved to [index] (clamped). */
fun movedTab(tabs: List<ChatTab>, tab: ChatTab, index: Int): List<ChatTab> {
    val from = tabs.indexOfFirst { it.sameChat(tab) }
    if (from < 0) return tabs
    val list = tabs.toMutableList()
    val item = list.removeAt(from)
    list.add(index.coerceIn(0, list.size), item)
    return list
}
