package dev.hermeskotlin.core.sessions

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

/**
 * The folders the user files a gateway's chats in (Home, Work…) and the chats they marked Done. Kept on this device
 * only: the gateway has nowhere to hold them, and a chat filed here stays where it is on the gateway (its project,
 * pins and archive are the gateway's).
 */
@Serializable
data class ChatFolderBook(
    /** The folders, in the order they were made. */
    val folders: List<String> = emptyList(),
    /** Chat id to the folder it is filed in. */
    val filed: Map<String, String> = emptyMap(),
    /** The chats marked Done. */
    val done: Set<String> = emptySet(),
) {
    fun folderOf(chatId: String): String? = filed[chatId]?.takeIf { it in folders }

    fun isDone(chatId: String): Boolean = chatId in done

    val isEmpty: Boolean get() = folders.isEmpty() && done.isEmpty()
}

/** The longest folder name kept; a longer one is cut there. */
const val CHAT_FOLDER_NAME_MAX = 40

/** [ChatFolderBook]s by gateway (its address), in the device's [KeyValueStore]. */
class ChatFolders(private val store: KeyValueStore) {

    private val _books = MutableStateFlow<Map<String, ChatFolderBook>>(emptyMap())

    /** Every gateway's book; empty until the first read or change. */
    val books: StateFlow<Map<String, ChatFolderBook>> = _books.asStateFlow()

    private val _doneIds = MutableStateFlow<Set<String>>(emptySet())

    /** The chats marked Done on any gateway, for list rows that don't know their gateway (chat ids don't repeat). */
    val doneIds: StateFlow<Set<String>> = _doneIds.asStateFlow()

    private val mutex = Mutex()
    private var loaded = false

    suspend fun book(gateway: String): ChatFolderBook = mutex.withLock { stored()[gateway] ?: ChatFolderBook() }

    /** Reads the stored books, once. */
    suspend fun load() {
        mutex.withLock { stored() }
    }

    /** Adds the folder [name] (trimmed) and returns it, or null when it is blank. One already there is kept. */
    suspend fun addFolder(gateway: String, name: String): String? {
        val folder = chatFolderName(name) ?: return null
        edit(gateway) { book -> if (book.folders.any { it.equals(folder, ignoreCase = true) }) book else book.copy(folders = book.folders + folder) }
        return book(gateway).folders.first { it.equals(folder, ignoreCase = true) }
    }

    /** Renames [from] to [to]; its chats go with it. A blank or taken name changes nothing. */
    suspend fun renameFolder(gateway: String, from: String, to: String) {
        val folder = chatFolderName(to) ?: return
        edit(gateway) { book ->
            if (from !in book.folders || book.folders.any { it != from && it.equals(folder, ignoreCase = true) }) return@edit book
            book.copy(
                folders = book.folders.map { if (it == from) folder else it },
                filed = book.filed.mapValues { (_, f) -> if (f == from) folder else f },
            )
        }
    }

    /** Removes [folder]; its chats are filed nowhere again (the chats themselves stay). */
    suspend fun deleteFolder(gateway: String, folder: String) = edit(gateway) { book ->
        book.copy(folders = book.folders - folder, filed = book.filed.filterValues { it != folder })
    }

    /** Files [chatId] in [folder], or in none when it is null. */
    suspend fun file(gateway: String, chatId: String, folder: String?) = edit(gateway) { book ->
        if (folder == null || folder !in book.folders) book.copy(filed = book.filed - chatId)
        else book.copy(filed = book.filed + (chatId to folder))
    }

    suspend fun setDone(gateway: String, chatId: String, done: Boolean) = edit(gateway) { book ->
        book.copy(done = if (done) book.done + chatId else book.done - chatId)
    }

    /** Forgets what is kept for chats that are gone (deleted on the gateway): their filing and Done mark. */
    suspend fun forget(gateway: String, chatIds: Collection<String>) = edit(gateway) { book ->
        book.copy(filed = book.filed - chatIds.toSet(), done = book.done - chatIds.toSet())
    }

    private suspend fun edit(gateway: String, transform: (ChatFolderBook) -> ChatFolderBook) = mutex.withLock {
        val books = stored()
        val before = books[gateway] ?: ChatFolderBook()
        val after = transform(before)
        if (after == before) return@withLock
        val next = if (after.isEmpty && after.filed.isEmpty()) books - gateway else books + (gateway to after)
        if (next.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, next))
        publish(next)
    }

    private fun publish(books: Map<String, ChatFolderBook>) {
        _books.value = books
        _doneIds.value = books.values.flatMapTo(HashSet()) { it.done }
    }

    private suspend fun stored(): Map<String, ChatFolderBook> {
        if (loaded) return _books.value
        val stored = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() } ?: emptyMap()
        loaded = true
        publish(stored)
        return stored
    }

    private companion object {
        const val KEY = "chat_folders.v1"
        val SERIALIZER = MapSerializer(String.serializer(), ChatFolderBook.serializer())
    }
}

/** [name] as a folder's name: trimmed, one line, at most [CHAT_FOLDER_NAME_MAX] characters; null when blank. */
fun chatFolderName(name: String): String? =
    name.lineSequence().joinToString(" ").trim().take(CHAT_FOLDER_NAME_MAX).trim().takeIf { it.isNotEmpty() }
