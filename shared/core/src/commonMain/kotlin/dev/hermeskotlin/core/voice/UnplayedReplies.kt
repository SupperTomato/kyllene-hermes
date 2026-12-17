package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * A reply whose reading aloud never got to its end (the earphones went, the voice failed, the app was closed), kept
 * for a Replay: reply [key] in [session] of [profile] on [gateway], its [text] as shown, and when it was kept ([at],
 * wall-clock ms).
 */
@Serializable
data class UnplayedReply(
    val key: String,
    val gateway: String,
    val profile: String? = null,
    val session: String? = null,
    val text: String,
    val at: Long,
)

/**
 * The replies that didn't play to the end, kept on this device only, so a manual Replay still works after the app was
 * closed (after hermes-voice's UnplayedReplyStore, MIT): at most [maxEntries], each for [ttlMs], dropped once heard.
 * The text is the answer already in the chat; it's never sent anywhere. A reading is kept when it starts and let go
 * when it's heard to the end or stopped on purpose, so a reading the app was killed in the middle of is still here.
 */
class UnplayedReplyStore(
    private val store: KeyValueStore,
    private val now: () -> Long,
    private val maxEntries: Int = MAX_ENTRIES,
    private val ttlMs: Long = TTL_MS,
) {
    private val mutex = Mutex()
    private var loaded = false
    private val _entries = MutableStateFlow<List<UnplayedReply>>(emptyList())

    /** The kept replies, oldest first; empty until [refresh] or a change has read them. */
    val entries: StateFlow<List<UnplayedReply>> = _entries.asStateFlow()

    /** Reads the kept replies, letting expired (or future-dated, a clock set back) ones go. */
    suspend fun refresh(): List<UnplayedReply> = mutex.withLock { live() }

    suspend fun keep(reply: UnplayedReply) {
        if (reply.text.isBlank()) return
        mutex.withLock {
            val kept = live().filter { it.key != reply.key } + reply
            save(kept.takeLast(maxEntries))
        }
    }

    /** Reply [key] was heard to its end, or let go: it isn't offered again. */
    suspend fun heard(key: String) = mutex.withLock {
        val kept = live()
        if (kept.any { it.key == key }) save(kept.filter { it.key != key })
    }

    suspend fun clear() = mutex.withLock { save(emptyList()) }

    /** The newest kept reply of [session] on [gateway]; null when there's none. */
    fun latestFor(gateway: String, session: String?): UnplayedReply? =
        session?.let { s -> _entries.value.lastOrNull { it.gateway == gateway && it.session == s } }

    private suspend fun live(): List<UnplayedReply> {
        val stored = if (loaded) _entries.value else load()
        loaded = true
        val at = now()
        val live = stored.filter { at - it.at in 0..ttlMs }
        if (live.size != stored.size || _entries.value != live) save(live)
        return live
    }

    private suspend fun load(): List<UnplayedReply> = runCatching {
        store.get(KEY)?.let { HermesJson.decodeFromString(ListSerializer(UnplayedReply.serializer()), it) }
    }.getOrNull().orEmpty()

    private suspend fun save(entries: List<UnplayedReply>) {
        _entries.value = entries
        runCatching { store.put(KEY, HermesJson.encodeToString(ListSerializer(UnplayedReply.serializer()), entries)) }
    }

    companion object {
        const val KEY = "voiceoutput3.unplayed.v1"
        const val MAX_ENTRIES = 20
        const val TTL_MS = 24 * 60 * 60 * 1000L
    }
}
