package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.cache.OfflineCache
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.sessions.SessionListFilter
import dev.hermeskotlin.core.sessions.SessionMessage

/** A message found in a chat saved on this device: [messageKey] opens the chat there (`row-<id>`). */
data class CachedChatHit(
    val sessionId: String,
    val title: String?,
    val messageKey: String?,
    val role: String?,
    val snippet: String,
    /** When the message was written (epoch seconds), when known. */
    val at: Double?,
)

/**
 * Full-text search of the chats kept on this device ([OfflineCache]), so old answers can be found while the gateway
 * can't be reached. The copies are sealed with a device key, so they're opened and matched here rather than kept in a
 * second, readable index: a search reads up to [MAX_CHATS] of the newest saved chats.
 */
class CachedChatSearch(private val cache: OfflineCache) {

    suspend fun search(gateway: GatewayUrl, profile: String?, query: String): List<CachedChatHit> {
        val words = searchWords(query)
        if (words.isEmpty()) return emptyList()
        val titles = buildMap {
            for (filter in SessionListFilter.entries) {
                cache.savedList(gateway, profile, filter)?.sessions?.forEach { put(it.id, it.title?.takeIf { t -> t.isNotBlank() } ?: it.preview) }
            }
        }
        val hits = mutableListOf<CachedChatHit>()
        for ((id, _) in cache.savedChats(gateway, profile).take(MAX_CHATS)) {
            val rows = cache.savedTranscript(gateway, profile, id)?.rows.orEmpty()
            hits += searchCachedRows(id, titles[id], rows, words)
            if (hits.size >= MAX_HITS * 2) break
        }
        return hits.sortedByDescending { it.at ?: 0.0 }.take(MAX_HITS)
    }

    companion object {
        const val MAX_CHATS = 200
        const val MAX_HITS = 40
        const val HITS_PER_CHAT = 3
    }
}

/**
 * The prompts and replies of one saved chat that hold every one of [words] (lower-cased), newest first, at most
 * [CachedChatSearch.HITS_PER_CHAT]; when none does but the chat's [title] holds them all, the chat itself.
 */
fun searchCachedRows(sessionId: String, title: String?, rows: List<SessionMessage>, words: List<String>): List<CachedChatHit> {
    if (words.isEmpty()) return emptyList()
    val found = rows.asReversed().asSequence()
        .filter { (it.role == "user" || it.role == "assistant") && !it.isHidden }
        .mapNotNull { row ->
            val text = row.text
            if (!matchesAll(text, words)) return@mapNotNull null
            CachedChatHit(sessionId, title, row.id?.let { "row-$it" }, row.role, searchSnippet(text, words) ?: return@mapNotNull null, row.timestamp)
        }
        .take(CachedChatSearch.HITS_PER_CHAT)
        .toList()
    if (found.isNotEmpty()) return found
    if (title != null && matchesAll(title, words)) {
        return listOf(CachedChatHit(sessionId, title, null, null, title, rows.lastOrNull()?.timestamp))
    }
    return emptyList()
}
