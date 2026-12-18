package dev.hermeskotlin.core.messages4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * One daily limit on the texts Luna sends, shared by every path that sends one: Hermes's replies to the trusted number
 * and the agent's own texts (`phone_compose` with direct sending). A text claims its place before it goes to Android,
 * under an id, so asking twice for one text counts once; a place is given back only when it's certain the text never
 * reached Android. After robotOS's HermesSmsQuota (MIT, windoze95/robotOS @8c5ddb5).
 */
class SmsQuota(private val store: KeyValueStore, private val today: () -> Long) {
    @Serializable
    private data class State(val day: Long = -1, val count: Int = 0, val ids: List<String> = emptyList())

    private val lock = Mutex()

    private suspend fun read(): State = runCatching { store.get(KEY)?.let { HermesJson.decodeFromString(State.serializer(), it) } }.getOrNull() ?: State()

    private suspend fun write(state: State) = store.put(KEY, HermesJson.encodeToString(State.serializer(), state))

    suspend fun sentToday(): Int = lock.withLock { read().let { if (it.day == today()) it.count else 0 } }

    /** Takes a place for the text [id] within [limit] a day; true when it may go (or already had its place). */
    suspend fun claim(id: String, limit: Int): Boolean = lock.withLock {
        val day = today()
        val state = read().let { if (it.day == day) it else State(day) }
        if (id in state.ids) return@withLock true
        if (state.count >= limit) return@withLock false
        write(State(day, state.count + 1, (state.ids + id).takeLast(MAX_IDS)))
        true
    }

    /** Gives [id]'s place back: only when the text certainly never reached Android. */
    suspend fun release(id: String) = lock.withLock {
        val state = read()
        if (state.day != today() || id !in state.ids) return@withLock
        write(State(state.day, (state.count - 1).coerceAtLeast(0), state.ids - id))
    }

    private companion object {
        const val KEY = "messages4.sms_quota"
        const val MAX_IDS = 500
    }
}

/** Phone numbers written two ways ("+44 20 7946 0000", "020 7946 0000") that are the same number. */
object Messages4Numbers {
    fun digits(number: String): String = number.filter { it.isDigit() }

    /**
     * Whether [a] and [b] are one number: equal digits, or the same last 9 digits when both have at least that many (a
     * country code written or not). Short codes (under 7 digits) must match exactly.
     */
    fun same(a: String, b: String): Boolean {
        val x = digits(a)
        val y = digits(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        if (x.length < 7 || y.length < 7) return false
        val tail = minOf(9, x.length, y.length)
        return x.takeLast(tail) == y.takeLast(tail)
    }

    /** A number the user may type for the trusted number: digits, spaces, dashes, brackets and a leading +, 7-20 digits. */
    fun valid(number: String): Boolean {
        val t = number.trim()
        if (t.isEmpty() || t.any { !(it.isDigit() || it in " -()+." ) } || t.drop(1).contains('+')) return false
        return digits(t).length in 7..20
    }
}

/** A text from the trusted number, waiting for Hermes or for the reply to go back. */
@Serializable
data class RelayText(
    val id: String,
    val from: String,
    val body: String,
    val receivedAt: Long,
    val state: State = State.Waiting,
    val tries: Int = 0,
    val reply: String? = null,
    val note: String? = null,
) {
    @Serializable
    enum class State {
        /** Not yet handed to Hermes. */
        Waiting,

        /** Handed to Hermes; whether it got there may be unknown, so it's never handed again. */
        Submitted,

        /** Hermes replied; the reply waits to go back by text (or for the user's Allow). */
        Replying,

        /** The reply went back, or the user was told why not. */
        Done,
    }
}

/**
 * The SMS relay's queue (R3-33-7, after robotOS's HermesTexts, MIT): a text from the trusted number waits here until
 * Hermes has it, and expires after [EXPIRES_MS]. A submission whose outcome is unknown (the link dropped while it went)
 * is never repeated: the user is told to look in the chat instead. Kept in the app's encrypted store, so a restart
 * picks up where it was.
 */
class RelayQueue(private val store: KeyValueStore, private val now: () -> Long) {
    private val lock = Mutex()

    private suspend fun read(): List<RelayText> =
        runCatching { store.get(KEY)?.let { HermesJson.decodeFromString(ListSerializer(RelayText.serializer()), it) } }.getOrNull().orEmpty()

    private suspend fun write(all: List<RelayText>) = store.put(KEY, HermesJson.encodeToString(ListSerializer(RelayText.serializer()), all.takeLast(MAX)))

    /** Adds a text unless one with its id is there already; false for a repeat. */
    suspend fun add(text: RelayText): Boolean = lock.withLock {
        val all = read()
        if (all.any { it.id == text.id }) return@withLock false
        write(all.filter { it.state != RelayText.State.Done } + text)
        true
    }

    suspend fun all(): List<RelayText> = lock.withLock { read() }

    suspend fun update(id: String, change: (RelayText) -> RelayText) = lock.withLock {
        write(read().map { if (it.id == id) change(it) else it })
    }

    /** The texts waiting that are older than [EXPIRES_MS]: taken out and handed back, so the sender can be told. */
    suspend fun expire(): List<RelayText> = lock.withLock {
        val all = read()
        val (old, keep) = all.partition { it.state == RelayText.State.Waiting && now() - it.receivedAt > EXPIRES_MS }
        if (old.isNotEmpty()) write(keep)
        old
    }

    suspend fun clear() = lock.withLock { store.remove(KEY) }

    companion object {
        const val EXPIRES_MS = 30 * 60_000L
        const val MAX = 50
        private const val KEY = "messages4.relay_queue"

        /** The longest reply that goes back by text: about four SMS parts. */
        const val MAX_REPLY = 600

        fun fit(reply: String): String {
            val t = reply.trim()
            return if (t.length <= MAX_REPLY) t else t.take(MAX_REPLY - 1).trimEnd() + "…"
        }

        /** What Hermes is asked: the text, marked as the user's own from their other phone. */
        fun prompt(body: String): String =
            "[Texted from the user's trusted number by SMS. Reply in plain text, briefly: the reply goes back by SMS, " +
                "at most $MAX_REPLY characters, no Markdown.]\n\n" + body.trim()
    }
}
