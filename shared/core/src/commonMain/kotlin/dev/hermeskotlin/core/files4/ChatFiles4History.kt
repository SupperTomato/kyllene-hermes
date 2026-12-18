package dev.hermeskotlin.core.files4

import dev.hermeskotlin.core.chat.SessionDocument
import dev.hermeskotlin.core.chat.documentsOf
import dev.hermeskotlin.core.chat.historyToMessages
import dev.hermeskotlin.core.sessions.SessionMessage
import kotlinx.coroutines.CancellationException

/** What the chat's Files page found further back: the documents, newest first, whether there is more, and whether the last read failed. */
data class ChatFiles4Older(val documents: List<SessionDocument>, val hasOlder: Boolean, val failed: Boolean)

/**
 * The files a chat carried further back than the transcript on screen, read from the gateway's stored messages a page
 * at a time when the person taps for more (upstream PR #690's Files history), never in the background. It pages
 * separately from the transcript, so browsing older files neither loads them into the chat nor moves its place.
 * [readPage] reads `limit` rows ending `offset` rows before the newest, as `GET /api/sessions/{id}/messages` does;
 * null when the read failed. Each tap reads at most [pagesPerTap] pages, and stops early once [wanted] new files turned up.
 */
class ChatFiles4History(
    private val cwd: String?,
    private val pageSize: Int = PAGE_ROWS,
    private val pagesPerTap: Int = PAGES_PER_TAP,
    private val readPage: suspend (offset: Int, limit: Int) -> List<SessionMessage>?,
) {
    private var offset = 0
    private val found = LinkedHashMap<String, SessionDocument>()
    private var hasOlder = true

    /** What has been found so far, without reading. */
    val current: ChatFiles4Older get() = ChatFiles4Older(found.values.toList(), hasOlder, failed = false)

    /** Reads older pages until [wanted] files not in [known] (keys from [chatFiles4Key]) have turned up, or the pages for one tap are used. */
    suspend fun loadMore(known: Set<String> = emptySet(), wanted: Int = WANTED_PER_TAP): ChatFiles4Older {
        var added = 0
        repeat(pagesPerTap) {
            if (!hasOlder || added >= wanted) return current
            val page = try {
                readPage(offset, pageSize)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return ChatFiles4Older(found.values.toList(), hasOlder, failed = true)
            offset += page.size
            hasOlder = page.size >= pageSize
            // A page cut mid-turn still names its files: each file is keyed by its path, so the rest of the turn on the
            // next page can't add it twice.
            val documents = runCatching { documentsOf(historyToMessages(page), cwd) }.getOrDefault(emptyList()).asReversed()
            for (document in documents) {
                val key = chatFiles4Key(document)
                if (key in found) continue
                found[key] = document
                if (key !in known) added++
            }
        }
        return current
    }

    companion object {
        const val PAGE_ROWS = 60
        const val PAGES_PER_TAP = 4
        const val WANTED_PER_TAP = 24
    }
}

/** One file's identity on the Files page: its path on the gateway, or who sent it and its name when it has none. */
fun chatFiles4Key(document: SessionDocument): String = document.file?.path ?: "${document.origin}:${document.name}"

/** The transcript's documents (newest first) followed by the older ones not among them. */
fun chatFiles4Merge(live: List<SessionDocument>, older: List<SessionDocument>): List<SessionDocument> {
    val keys = live.mapTo(HashSet()) { chatFiles4Key(it) }
    return live + older.filter { chatFiles4Key(it) !in keys }
}
