package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One notification held in quiet hours: what it said, and the chat a tap on the digest's line would open. */
@Serializable
data class Notify3Held(
    val kind: String,
    val title: String,
    val text: String = "",
    val at: Long = 0,
    /** The stored chat it's about, when it's about one. */
    val chat: String? = null,
)

/**
 * The notifications held in quiet hours ([Notify3Verdict.Hold]), kept on the phone (so a restart in the night loses
 * none) until quiet hours end and they're told as one digest. At most [MAX_HELD], oldest dropped first; a held
 * notification about a chat replaces that chat's earlier one, so a chatty chat is one line.
 */
class Notify3Digest(private val store: KeyValueStore) {
    private val lock = Mutex()

    suspend fun hold(item: Notify3Held) = lock.withLock {
        val now = read()
        val kept = if (item.chat != null) now.filterNot { it.chat == item.chat && it.kind == item.kind } else now
        write((kept + item).takeLast(MAX_HELD))
    }

    /** What's held, oldest first, without taking it. */
    suspend fun held(): List<Notify3Held> = lock.withLock { read() }

    /** Takes everything held, for the digest. */
    suspend fun take(): List<Notify3Held> = lock.withLock {
        val now = read()
        if (now.isNotEmpty()) store.remove(KEY)
        now
    }

    private suspend fun read(): List<Notify3Held> = store.get(KEY)
        ?.let { runCatching { HermesJson.decodeFromString(ListSerializer(Notify3Held.serializer()), it) }.getOrNull() }
        .orEmpty()

    private suspend fun write(items: List<Notify3Held>) =
        store.put(KEY, HermesJson.encodeToString(ListSerializer(Notify3Held.serializer()), items))

    companion object {
        const val MAX_HELD = 50
        private const val KEY = "notify3.digest.v1"

        /** The digest's lines, newest first, at most [lines]: each held notification's title and the start of its text. */
        fun lines(items: List<Notify3Held>, lines: Int = 6, width: Int = 80): List<String> =
            items.sortedByDescending { it.at }.take(lines).map { held ->
                val text = held.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                val line = if (text.isEmpty()) held.title else "${held.title}: $text"
                if (line.length > width) line.take(width - 1).trimEnd() + "…" else line
            }
    }
}

/**
 * Counts the notifications told today, for the daily cap ([dev.hermeskotlin.core.settings.AppSettings.notifyDailyCap]).
 * A new [day] (a date's number on this phone's clock) starts the count over. Requests and tests aren't counted.
 * Used from the main thread only.
 */
class Notify3DailyCount {
    private var day = -1L
    private var count = 0

    fun today(day: Long): Int = if (day == this.day) count else 0

    fun told(day: Long) {
        if (day != this.day) {
            this.day = day
            count = 0
        }
        count++
    }
}
