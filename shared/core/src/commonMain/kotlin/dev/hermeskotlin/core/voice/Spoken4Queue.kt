package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable
data class Spoken4QueueEntry(
    val gateway: String,
    val profile: String?,
    val key: String,
    val paragraphs: List<String>,
    val next: Int = 0,
) {
    fun sameReply(other: Spoken4QueueEntry) = gateway == other.gateway && profile == other.profile &&
        key == other.key && paragraphs == other.paragraphs
}

/** Keep Markdown fences intact while finding paragraph boundaries. Read aloud does the speech cleanup. */
fun spoken4Paragraphs(reply: String): List<String> {
    val paragraphs = mutableListOf<String>()
    val block = StringBuilder()
    var fence: String? = null
    fun finish() {
        readAloudText(block.toString()).takeIf { it.isNotBlank() }?.let(paragraphs::add)
        block.clear()
    }
    for (line in reply.lineSequence()) {
        val trimmed = line.trimStart()
        val marker = when {
            trimmed.startsWith("```") -> "```"
            trimmed.startsWith("~~~") -> "~~~"
            else -> null
        }
        if (marker != null && fence == null) {
            finish()
            fence = marker
        } else if (marker != null && marker == fence) {
            fence = null
        } else if (fence == null) {
            if (line.isBlank()) finish() else block.appendLine(line)
        }
    }
    finish()
    return paragraphs
}

/** Persist each checkpoint before publishing it. An interrupted paragraph is replayed from its start. */
class Spoken4Queue(private val store: KeyValueStore) {
    private val lock = Mutex()
    private val state = MutableStateFlow<List<Spoken4QueueEntry>>(emptyList())
    val entries = state.asStateFlow()
    private var loaded = false

    suspend fun load() = lock.withLock { loadLocked() }

    suspend fun add(entry: Spoken4QueueEntry): Boolean = lock.withLock {
        loadLocked()
        if (entry.paragraphs.isEmpty()) return@withLock false
        if (state.value.any { it.sameReply(entry) }) return@withLock true
        if (state.value.size >= MAX_ENTRIES) return@withLock false
        save(state.value + entry.copy(next = 0))
        true
    }

    suspend fun remove(entry: Spoken4QueueEntry) = lock.withLock {
        loadLocked()
        val updated = state.value.filterNot { it.sameReply(entry) }
        if (updated != state.value) save(updated)
    }

    suspend fun complete(entry: Spoken4QueueEntry): Spoken4QueueEntry? = lock.withLock {
        loadLocked()
        val entries = state.value
        val index = entries.indexOf(entry)
        if (index < 0) return@withLock null
        val next = entry.copy(next = entry.next + 1).takeIf { it.next < it.paragraphs.size }
        val updated = entries.toMutableList()
        if (next == null) updated.removeAt(index) else updated[index] = next
        save(updated)
        next
    }

    private suspend fun loadLocked() {
        if (loaded) return
        state.value = store.get(KEY)?.let { raw ->
            runCatching { HermesJson.decodeFromString<List<Spoken4QueueEntry>>(raw) }.getOrNull()
        }.orEmpty().filter { it.next in it.paragraphs.indices }.take(MAX_ENTRIES)
        loaded = true
    }

    private suspend fun save(entries: List<Spoken4QueueEntry>) {
        store.put(KEY, HermesJson.encodeToString(entries))
        state.value = entries
    }

    private companion object {
        const val KEY = "luna-listening-queue-v1"
        const val MAX_ENTRIES = 30
    }
}
