package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * One push this phone accepted ([158]): where it came from ([source]: `anywhere`, Notifications anywhere, or `connector`), what it was
 * ([kind]), the bot and chat it is about, and what it said, kept whole up to [Push4PushLog.MAX_TEXT].
 */
@Serializable
data class Push4LogEntry(
    val id: String,
    /** Unix seconds. */
    val at: Long,
    val gateway: String? = null,
    val source: String,
    val kind: String,
    val bot: String? = null,
    val title: String = "",
    val text: String = "",
    val session: String? = null,
)

/**
 * Every push this phone accepted, newest first, kept on the phone only: at most [MAX_ENTRIES], none older than
 * [MAX_AGE_SECONDS]. Lives in the app's credential store (not the settings, so never in a backup or an export), and is
 * cleared with the Inbox.
 */
class Push4PushLog(private val store: KeyValueStore, private val now: () -> Long = { getTimeMillis() / 1000 }) {
    private val lock = Mutex()
    private var loaded = false
    private val _entries = MutableStateFlow<List<Push4LogEntry>>(emptyList())
    val entries: StateFlow<List<Push4LogEntry>> = _entries.asStateFlow()

    suspend fun load() = lock.withLock { ensure() }

    suspend fun add(entry: Push4LogEntry) = lock.withLock {
        ensure()
        val clean = entry.copy(text = entry.text.take(MAX_TEXT), title = entry.title.take(MAX_TITLE))
        save((listOf(clean) + _entries.value.filter { it.id != entry.id }))
    }

    suspend fun remove(id: String) = lock.withLock {
        ensure()
        save(_entries.value.filter { it.id != id })
    }

    /** Forgets [gateway]'s pushes, when the gateway itself (and so its Inbox) is forgotten. */
    suspend fun forget(gateway: String) = lock.withLock {
        ensure()
        save(_entries.value.filter { it.gateway != gateway })
    }

    /** Clears the log, with the Inbox. */
    suspend fun clear() = lock.withLock {
        loaded = true
        _entries.value = emptyList()
        store.remove(KEY)
    }

    private suspend fun ensure() {
        if (loaded) return
        loaded = true
        _entries.value = trim(store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty())
    }

    private suspend fun save(entries: List<Push4LogEntry>) {
        val kept = trim(entries)
        _entries.value = kept
        if (kept.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, kept))
    }

    private fun trim(entries: List<Push4LogEntry>): List<Push4LogEntry> {
        val t = now()
        return entries.filter { t - it.at <= MAX_AGE_SECONDS }.sortedByDescending { it.at }.take(MAX_ENTRIES)
    }

    companion object {
        const val MAX_ENTRIES = 200
        const val MAX_AGE_SECONDS = 30L * 86_400
        const val MAX_TEXT = 4_000
        const val MAX_TITLE = 120
        const val KEY = "push4.log.v1"
        private val SERIALIZER = ListSerializer(Push4LogEntry.serializer())
    }
}

/**
 * The proposal numbers a message carries as `[proposal:N]` markers (a third-party proposals plugin), in order, each
 * once: what Approve and Deny answer with `/proposal yes N` or `/proposal no N`.
 */
fun push4Proposals(text: String): List<Int> =
    Regex("\\[proposal:(\\d{1,9})]").findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().take(MAX_PROPOSALS).toList()

/** The command that answers proposal [number]. */
fun push4ProposalCommand(number: Int, approve: Boolean): String = "/proposal ${if (approve) "yes" else "no"} $number"

private const val MAX_PROPOSALS = 3
