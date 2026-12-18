package dev.hermeskotlin.core.chatextras4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * One step the user (not the agent) has to do, kept with the chat it came from ("For me"). After Gibbous's human
 * tasks (mfiumara/gibbous docs/human-tasks.md, server/humanTasks.ts; MIT): text trimmed to [ForMeTasks.MAX_TEXT],
 * who filed it ([by]: "user", or "agent" for one the agent filed with the opt-in tool), and when it was done.
 */
@Serializable
data class ForMeTask(
    val id: String,
    val text: String,
    /** Epoch ms it was added. */
    val at: Long,
    /** "user" or "agent". */
    val by: String = BY_USER,
    /** Epoch ms it was ticked off; null while open. */
    val doneAt: Long? = null,
) {
    val open: Boolean get() = doneAt == null

    companion object {
        const val BY_USER = "user"
        const val BY_AGENT = "agent"
    }
}

/**
 * Every chat's For me list, on this device only (nothing goes to the gateway): by chat ([forMeChatKey]), oldest
 * first. A chat keeps at most [MAX_PER_CHAT] tasks; when a new one would go past it the oldest done one goes first,
 * then the oldest open one.
 */
class ForMeTasks(private val store: KeyValueStore, private val now: () -> Long) {
    private val mutex = Mutex()
    private var loaded = false
    private var seq = 0L
    private val _tasks = MutableStateFlow<Map<String, List<ForMeTask>>>(emptyMap())

    val tasks: StateFlow<Map<String, List<ForMeTask>>> = _tasks.asStateFlow()

    suspend fun load() {
        mutex.withLock { stored() }
    }

    /** Adds [text] to [chat]'s list; null when there's nothing to add (blank, or already open there). */
    suspend fun add(chat: String, text: String, by: String = ForMeTask.BY_USER): ForMeTask? = mutex.withLock {
        val clean = cleanTaskText(text) ?: return@withLock null
        val all = stored()
        val list = all[chat].orEmpty()
        if (list.any { it.open && it.text.equals(clean, ignoreCase = true) }) return@withLock null
        val task = ForMeTask(newId(), clean, now(), by)
        write(all + (chat to trimmed(list + task)))
        task
    }

    /** Adds up to [MAX_BATCH] items at once (the agent's batch); the ones actually added. */
    suspend fun addAll(chat: String, texts: List<String>, by: String): List<ForMeTask> {
        val added = mutableListOf<ForMeTask>()
        for (text in texts.take(MAX_BATCH)) add(chat, text, by)?.let(added::add)
        return added
    }

    /** Ticks [id] off in [chat], or opens it again. */
    suspend fun toggle(chat: String, id: String) = mutex.withLock {
        val all = stored()
        val list = all[chat] ?: return@withLock
        val next = list.map { if (it.id != id) it else it.copy(doneAt = if (it.open) now() else null) }
        write(all + (chat to next))
    }

    suspend fun edit(chat: String, id: String, text: String) = mutex.withLock {
        val clean = cleanTaskText(text) ?: return@withLock
        val all = stored()
        val list = all[chat] ?: return@withLock
        write(all + (chat to list.map { if (it.id == id) it.copy(text = clean) else it }))
    }

    suspend fun remove(chat: String, id: String) = mutex.withLock {
        val all = stored()
        val next = all[chat].orEmpty().filterNot { it.id == id }
        write(if (next.isEmpty()) all - chat else all + (chat to next))
    }

    /** Drops [chat]'s done tasks. */
    suspend fun clearDone(chat: String) = mutex.withLock {
        val all = stored()
        val next = all[chat].orEmpty().filter { it.open }
        write(if (next.isEmpty()) all - chat else all + (chat to next))
    }

    /** Drops the list of [chat] (it was deleted). */
    suspend fun forget(chat: String) = mutex.withLock {
        val all = stored()
        if (chat in all) write(all - chat)
    }

    private fun trimmed(list: List<ForMeTask>): List<ForMeTask> {
        var next = list
        while (next.size > MAX_PER_CHAT) {
            val drop = next.firstOrNull { !it.open } ?: next.first()
            next = next - drop
        }
        return next
    }

    private fun newId(): String = "t${now().toString(36)}${(seq++).toString(36)}"

    private suspend fun write(all: Map<String, List<ForMeTask>>) {
        if (all.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, all))
        _tasks.value = all
    }

    private suspend fun stored(): Map<String, List<ForMeTask>> {
        if (loaded) return _tasks.value
        val all = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()
        loaded = true
        _tasks.value = all
        return all
    }

    companion object {
        /** A task is a short line, as Gibbous keeps them. */
        const val MAX_TEXT = 140

        /** One chat's list keeps this many. */
        const val MAX_PER_CHAT = 50

        /** The most the agent files in one call. */
        const val MAX_BATCH = 10

        private const val KEY = "chatextras4.forme.v1"
        private val SERIALIZER = MapSerializer(String.serializer(), ListSerializer(ForMeTask.serializer()))
    }
}

/** Which chat a list belongs to: the gateway's address, the profile (empty for the launch one) and the stored id. */
fun forMeChatKey(gateway: String, profile: String?, sessionId: String): String = "$gateway|${profile.orEmpty()}|$sessionId"

/** The stored session id in a [forMeChatKey]. */
fun forMeSessionId(chatKey: String): String = chatKey.substringAfterLast('|')

/**
 * A task's line from a paragraph or list item: list marks, checkboxes and Markdown emphasis taken off, spaces folded,
 * cut to [ForMeTasks.MAX_TEXT] at a word; null when nothing is left.
 */
fun cleanTaskText(text: String): String? {
    var line = text.replace(Regex("\\s+"), " ").trim()
    line = line.replace(Regex("^(?:[-*+•]\\s+|\\d{1,3}[.)]\\s+)"), "")
    line = line.replace(Regex("^\\[[ xX]]\\s+"), "")
    line = line.replace("**", "").replace("__", "").replace("`", "").trim()
    if (line.isEmpty()) return null
    if (line.length <= ForMeTasks.MAX_TEXT) return line
    val cut = line.take(ForMeTasks.MAX_TEXT - 1)
    val space = cut.lastIndexOf(' ')
    return (if (space > ForMeTasks.MAX_TEXT / 2) cut.take(space) else cut).trimEnd() + "…"
}

/** How many open tasks all lists hold, for a badge. */
fun Map<String, List<ForMeTask>>.openCount(): Int = values.sumOf { list -> list.count { it.open } }

/**
 * The lines of a reply that could each be a task, for Add to For me: list items and checkboxes first, as they're
 * written, then short paragraphs (a long one is an explanation, not a step). Code blocks, tables, headings and quotes
 * are left out. At most [limit], each already cleaned ([cleanTaskText]).
 */
fun forMeCandidates(reply: String, limit: Int = 30): List<String> {
    val items = mutableListOf<String>()
    val paragraphs = mutableListOf<String>()
    var inFence = false
    val paragraph = StringBuilder()
    fun endParagraph() {
        val text = paragraph.toString().trim()
        paragraph.clear()
        if (text.isNotEmpty() && text.length <= MAX_PARAGRAPH) cleanTaskText(text)?.let(paragraphs::add)
    }
    for (raw in reply.lineSequence()) {
        val line = raw.trim()
        if (line.startsWith("```") || line.startsWith("~~~")) {
            endParagraph()
            inFence = !inFence
            continue
        }
        if (inFence) continue
        when {
            line.isEmpty() -> endParagraph()
            LIST_ITEM.containsMatchIn(line) -> {
                endParagraph()
                cleanTaskText(line)?.let(items::add)
            }
            line.startsWith("#") || line.startsWith(">") || line.startsWith("|") -> endParagraph()
            else -> paragraph.append(' ').append(line)
        }
    }
    endParagraph()
    return (items + paragraphs).distinct().take(limit)
}

private val LIST_ITEM = Regex("^(?:[-*+•]|\\d{1,3}[.)])\\s+\\S")

/** A paragraph longer than this reads as an explanation, not a step. */
private const val MAX_PARAGRAPH = 280

/**
 * The calls of Hermes's `request_human_task` already filed, so a reply drawn again (scrolled back, reopened, on another
 * screen) never files its items twice. Kept beside the lists, the newest [MAX_CALLS].
 */
class ForMeFiledCalls(private val store: KeyValueStore) {
    private val mutex = Mutex()

    /** Records [callId]; true the first time only. */
    suspend fun claim(callId: String): Boolean = mutex.withLock {
        val seen = store.get(KEY)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
        if (callId in seen) return@withLock false
        store.put(KEY, (seen + callId).takeLast(MAX_CALLS).joinToString("\n"))
        true
    }

    suspend fun filed(callId: String): Boolean = mutex.withLock {
        store.get(KEY)?.split('\n')?.contains(callId) == true
    }

    companion object {
        const val MAX_CALLS = 200
        private const val KEY = "chatextras4.forme.v1.filed_calls"
    }
}
