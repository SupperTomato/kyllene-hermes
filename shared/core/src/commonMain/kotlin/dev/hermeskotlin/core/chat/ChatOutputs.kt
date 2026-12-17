package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.SessionListFilter
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Who put a file into the chat: the person attaching it, or a reply delivering it. */
enum class DocumentOrigin { Sent, Produced }

/**
 * A file or picture a chat has carried, for the chat's Files sheet and the Library. [file] is where the gateway
 * keeps it; null when there is nothing to fetch, e.g. an attachment this device just sent (the chat names its path
 * only once reloaded) or a file the prompt named relatively in a chat whose folder isn't known.
 */
data class SessionDocument(
    val name: String,
    val origin: DocumentOrigin,
    val isImage: Boolean,
    val file: GatewayFile?,
)

/**
 * Every file in [messages]: what the person attached ([DocumentOrigin.Sent]) and what replies delivered
 * ([DocumentOrigin.Produced]: `MEDIA:` files, pictures on the gateway's disk, generated images), oldest first.
 * Derived from the transcript each time and kept nowhere; the files stay on the gateway until one is opened.
 * Web pictures are links, not files, so they are left out ([linksOf] has them). A file named relatively is
 * looked for in [cwd], the chat's folder.
 */
fun documentsOf(messages: List<ChatMessage>, cwd: String? = null): List<SessionDocument> {
    val found = LinkedHashMap<String, SessionDocument>()
    fun add(document: SessionDocument) {
        val key = document.file?.path ?: "${document.origin}:${document.name}"
        if (key !in found) found[key] = document
    }
    for (message in messages) {
        when (message) {
            is ChatMessage.User -> message.attachments.forEach { attachment ->
                val path = attachment.gatewayPath ?: attachment.refPath?.let { inFolder(it, cwd) }
                add(SessionDocument(attachment.name, DocumentOrigin.Sent, attachment.kind == AttachmentKind.Image, path?.let { GatewayFile(it) }))
            }
            is ChatMessage.Assistant -> {
                val generated = message.tools.mapNotNull { it.generatedImage }
                val media = generated.map { it.asMedia() } + extractReplyMedia(message.text, generated).second
                media.filter { it.generated || it.onGateway }.forEach { item ->
                    add(SessionDocument(item.name, DocumentOrigin.Produced, item.isImage, GatewayFile.fromLink(item.source)))
                }
            }
            else -> {}
        }
    }
    return found.values.toList()
}

/** The web links replies gave (`[text](https://…)` and bare `https://…`), in order, each once. */
fun linksOf(messages: List<ChatMessage>): List<String> {
    val found = LinkedHashSet<String>()
    messages.filterIsInstance<ChatMessage.Assistant>().forEach { reply ->
        WEB_LINK.findAll(reply.text).forEach { match ->
            found += match.value.trimEnd('.', ',', ';', ':', '!', '?', '\'', '"').let { link ->
                // A Markdown link's own `)` isn't part of the address unless it opened a `(` inside it.
                if (link.endsWith(")") && link.count { it == '(' } < link.count { it == ')' }) link.dropLast(1) else link
            }
        }
    }
    return found.toList()
}

private val WEB_LINK = Regex("""https?://[^\s<>\[\]`"]+""")

/** [path] as the gateway can read it: absolute and `~/` paths as they are, others joined to [cwd]; null without one. */
private fun inFolder(path: String, cwd: String?): String? {
    val clean = path.trim().trim('`', '"')
    if (clean.isEmpty()) return null
    if (clean.startsWith("/") || clean.startsWith("~/")) return clean
    val folder = cwd?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
    return "$folder/${clean.removePrefix("./")}"
}

/** One thing a chat produced, in the Library: a file or a link, with the chat it came from. */
data class LibraryItem(
    val sessionId: String,
    val chatTitle: String,
    /** When the chat was last active, epoch seconds; for the newest first. */
    val at: Double?,
    val document: SessionDocument? = null,
    val link: String? = null,
)

/** What the Library collected, and how many chats it couldn't read (they are left out, not fatal). */
data class LibraryContents(val items: List<LibraryItem>, val chatsRead: Int, val chatsSkipped: Int)

/**
 * The files and links the agent produced across the recent chats, as Hermes Desktop's Library collects them: the
 * index is built here from the chats' transcripts (`GET /api/sessions`, then each chat's messages), with nothing
 * stored on the gateway. Only what the agent delivered counts; what the person attached stays in the chat's own
 * Files sheet.
 */
class ChatOutputsLibrary(private val sessions: SessionsApi) {

    suspend fun collect(url: GatewayUrl, profile: String?, chats: Int = RECENT_CHATS, rowsPerChat: Int = ROWS_PER_CHAT): ApiResult<LibraryContents> {
        val page = when (val listed = sessions.list(url, limit = chats, filter = SessionListFilter.Recent, profile = profile)) {
            is ApiResult.Success -> listed.value.sessions
            is ApiResult.Failed -> return listed
            is ApiResult.Unavailable -> return listed
            ApiResult.SessionExpired -> return ApiResult.SessionExpired
            ApiResult.InvalidCredentials -> return ApiResult.InvalidCredentials
            ApiResult.RateLimited -> return ApiResult.RateLimited
        }
        val gate = Semaphore(READS_AT_ONCE)
        val read = coroutineScope {
            page.take(chats).map { chat ->
                async { gate.withPermit { itemsOf(url, profile, chat, rowsPerChat) } }
            }.awaitAll()
        }
        val items = read.filterNotNull().flatten().sortedByDescending { it.at ?: 0.0 }
        return ApiResult.Success(LibraryContents(items, chatsRead = read.count { it != null }, chatsSkipped = read.count { it == null }))
    }

    /** One chat's outputs; null when its messages couldn't be read. */
    private suspend fun itemsOf(url: GatewayUrl, profile: String?, chat: SessionSummary, rows: Int): List<LibraryItem>? {
        val messages = try {
            when (val page = sessions.messages(url, chat.id, limit = rows, profile = profile, inlineImages = false)) {
                is ApiResult.Success -> historyToMessages(page.value.messages)
                else -> return null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        return libraryItemsOf(chat, messages)
    }

    companion object {
        /** As many chats as Desktop's Library reads by default. */
        const val RECENT_CHATS = 30
        const val ROWS_PER_CHAT = 200
        private const val READS_AT_ONCE = 4

        /** [chat]'s produced files and links as Library items. */
        fun libraryItemsOf(chat: SessionSummary, messages: List<ChatMessage>): List<LibraryItem> {
            val title = chat.title?.takeIf { it.isNotBlank() } ?: chat.preview?.takeIf { it.isNotBlank() } ?: chat.id
            val at = chat.lastActive ?: chat.startedAt
            val files = documentsOf(messages).filter { it.origin == DocumentOrigin.Produced && it.file != null }
                .map { LibraryItem(chat.id, title, at, document = it) }
            val links = linksOf(messages).map { LibraryItem(chat.id, title, at, link = it) }
            return files + links
        }
    }
}
