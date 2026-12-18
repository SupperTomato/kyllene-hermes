package dev.hermeskotlin.core.chatnav4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/*
 * Side chats (chatnav4, R4-1-20): a new chat about one message of another, its first message quoting it. It stays out
 * of the chat list and is reached from the chat it came from, with a way back. The link is kept on this device only:
 * the gateway's own branch would end the chat it came from. After redde's side chats (FSL licence: written afresh from
 * what they do). Separate from reply threads, which live inside one chat.
 */

/** A side chat's way back: the chat it came from, its title then, and the start of the message it is about. */
@Serializable
data class SideChatLink(
    val parentId: String,
    val parentTitle: String? = null,
    val quote: String = "",
    val at: Long = 0,
)

/** The side chats by their own chat id, in the device's [KeyValueStore]. */
class SideChatLinkStore(private val store: KeyValueStore) {
    private val _links = MutableStateFlow<Map<String, SideChatLink>>(emptyMap())

    /** Every side chat by its id; empty until read. */
    val links: StateFlow<Map<String, SideChatLink>> = _links.asStateFlow()

    private val mutex = Mutex()
    private var loaded = false

    private suspend fun stored(): Map<String, SideChatLink> {
        if (loaded) return _links.value
        val read = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() } ?: emptyMap()
        loaded = true
        _links.value = read
        return read
    }

    suspend fun load() {
        mutex.withLock { stored() }
    }

    /** Links [childId] to the chat it came from. A chat is never its own side chat, nor one of its own side chats'. */
    suspend fun link(childId: String, link: SideChatLink) = mutex.withLock {
        val now = stored()
        if (childId == link.parentId || sideChatLineage(now, link.parentId).contains(childId)) return@withLock
        save(now + (childId to link))
    }

    /** Lets [childId] go back to the chat list as a chat of its own. */
    suspend fun unlink(childId: String) = mutex.withLock { save(stored() - childId) }

    /** Forgets side chats that are gone, and the links of those whose parent is gone (they show in the list again). */
    suspend fun forget(chatIds: Collection<String>) = mutex.withLock {
        val gone = chatIds.toSet()
        save(stored().filter { (child, link) -> child !in gone && link.parentId !in gone })
    }

    private suspend fun save(next: Map<String, SideChatLink>) {
        _links.value = next
        if (next.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, next))
    }

    private companion object {
        const val KEY = "chatnav4_side_chats.v1"
        val SERIALIZER = MapSerializer(String.serializer(), SideChatLink.serializer())
    }
}

/** The chats [id] came from, nearest first, as far as the links go (a loop stops it). */
fun sideChatLineage(links: Map<String, SideChatLink>, id: String): List<String> {
    val out = mutableListOf<String>()
    var at = links[id]?.parentId
    while (at != null && at !in out && at != id) {
        out += at
        at = links[at]?.parentId
    }
    return out
}

/** The side chats of [parentId], newest first. */
fun sideChatsOf(links: Map<String, SideChatLink>, parentId: String): List<Pair<String, SideChatLink>> =
    links.filterValues { it.parentId == parentId }.toList().sortedByDescending { it.second.at }

/** The message [text] as a side chat's opening quote: its first lines as Markdown quote lines, then a blank line. */
fun sideChatQuote(text: String, maxChars: Int = 600): String {
    val cut = text.trim().let { if (it.length > maxChars) it.take(maxChars).trimEnd() + "\u2026" else it }
    if (cut.isEmpty()) return ""
    return cut.lines().joinToString("\n") { "> $it".trimEnd() } + "\n\n"
}
