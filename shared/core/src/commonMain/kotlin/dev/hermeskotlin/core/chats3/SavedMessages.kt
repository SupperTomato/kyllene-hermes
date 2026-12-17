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

/**
 * A message the user saved from a chat: a copy of its [text] is kept, so it survives the chat being regenerated,
 * rewound, compacted or deleted. [messageKey] is where it sat in the transcript (`row-<id>` for a stored row), to
 * open the chat there again; [gateway] (its address) and [profile] (null: the launch profile) say whose chat it was.
 */
@Serializable
data class SavedMessage(
    val id: String,
    val gateway: String,
    val profile: String? = null,
    val sessionId: String,
    val chatTitle: String? = null,
    val messageKey: String,
    /** `user` or `assistant`. */
    val role: String,
    val text: String,
    /** Epoch ms. */
    val savedAt: Long,
) {
    /** The first line, trimmed, for a list row. */
    val preview: String get() = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
}

/**
 * The saved messages, on this device only (the encrypted key/value store), newest first. They're the user's own
 * picks, not the gateway's, so nothing here is sent anywhere.
 */
class SavedMessagesStore(private val store: KeyValueStore, private val now: () -> Long) {
    private val mutex = Mutex()
    private var loaded = false
    private val _saved = MutableStateFlow<List<SavedMessage>>(emptyList())

    /** Every saved message, newest first; empty until [load]. */
    val saved: StateFlow<List<SavedMessage>> = _saved.asStateFlow()

    suspend fun load() {
        mutex.withLock { stored() }
    }

    /** Whether the message [messageKey] of [sessionId] on [gateway] is saved. */
    fun isSaved(gateway: String, sessionId: String, messageKey: String): Boolean =
        _saved.value.any { it.gateway == gateway && it.sessionId == sessionId && it.messageKey == messageKey }

    /** Saves a copy of a message; saving the same one again keeps the first copy. Returns the saved entry. */
    suspend fun save(
        gateway: String,
        profile: String?,
        sessionId: String,
        chatTitle: String?,
        messageKey: String,
        role: String,
        text: String,
    ): SavedMessage = mutex.withLock {
        val list = stored()
        list.firstOrNull { it.gateway == gateway && it.sessionId == sessionId && it.messageKey == messageKey }?.let { return@withLock it }
        val at = now()
        val entry = SavedMessage("$at-${list.size}-${messageKey.hashCode().toUInt()}", gateway, profile, sessionId, chatTitle, messageKey, role, text, at)
        write((listOf(entry) + list).take(MAX_SAVED))
        entry
    }

    /** Takes [id] off the list; returns what was removed, for Undo. */
    suspend fun remove(id: String): SavedMessage? = mutex.withLock {
        val list = stored()
        val gone = list.firstOrNull { it.id == id } ?: return@withLock null
        write(list - gone)
        gone
    }

    /** Puts back an entry [remove] took, in date order. */
    suspend fun restore(entry: SavedMessage) = mutex.withLock {
        val list = stored()
        if (list.any { it.id == entry.id }) return@withLock
        write((list + entry).sortedByDescending { it.savedAt })
    }

    /** Takes off the saved message [messageKey] of [sessionId] (the Unsave in its menu). */
    suspend fun unsave(gateway: String, sessionId: String, messageKey: String) = mutex.withLock {
        val list = stored()
        val next = list.filterNot { it.gateway == gateway && it.sessionId == sessionId && it.messageKey == messageKey }
        if (next.size != list.size) write(next)
    }

    /** Forgets everything saved from [gateway] (the gateway was removed). */
    suspend fun forgetGateway(gateway: String) = mutex.withLock {
        val list = stored()
        val next = list.filterNot { it.gateway == gateway }
        if (next.size != list.size) write(next)
    }

    private suspend fun write(list: List<SavedMessage>) {
        if (list.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, list))
        _saved.value = list
    }

    private suspend fun stored(): List<SavedMessage> {
        if (loaded) return _saved.value
        val list = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()
        loaded = true
        _saved.value = list
        return list
    }

    companion object {
        /** The most kept; saving past it lets the oldest go. */
        const val MAX_SAVED = 500
        private const val KEY = "chats3.saved_messages.v1"
        private val SERIALIZER = ListSerializer(SavedMessage.serializer())
    }
}

/** [saved] on [gateway] whose text or chat title holds every word of [query] (case-insensitive), newest first. */
fun searchSavedMessages(saved: List<SavedMessage>, gateway: String, query: String): List<SavedMessage> {
    val words = searchWords(query)
    if (words.isEmpty()) return emptyList()
    return saved.filter { it.gateway == gateway && matchesAll("${it.chatTitle.orEmpty()}\n${it.text}", words) }
}

/** The words of a search, lower-cased; blanks dropped. */
fun searchWords(query: String): List<String> = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }

/** Whether [text] holds every one of [words] (already lower-cased). */
fun matchesAll(text: String, words: List<String>): Boolean {
    val folded = text.lowercase()
    return words.all { it in folded }
}

/**
 * A short excerpt of [text] around the first of [words], on one line, with an ellipsis where it was cut; null when
 * none of the words is in it.
 */
fun searchSnippet(text: String, words: List<String>, width: Int = 120): String? {
    val folded = text.lowercase()
    val at = words.mapNotNull { w -> folded.indexOf(w).takeIf { it >= 0 } }.minOrNull() ?: return null
    val start = (at - width / 3).coerceAtLeast(0)
    val end = (start + width).coerceAtMost(text.length)
    val cut = text.substring(start, end).replace(Regex("\\s+"), " ").trim()
    return (if (start > 0) "…" else "") + cut + (if (end < text.length) "…" else "")
}
