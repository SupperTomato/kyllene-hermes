package dev.hermeskotlin.core.diagnostics

import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A moment the connection code marks for the timing log; names only, never what was sent or where. */
enum class Ops4Step {
    /** A connect attempt begins (GatewayConnection's loop). */
    ConnectStart,

    /** The WebSocket ticket came back. */
    Ticket,

    /** The socket is open (the upgrade went through). */
    Socket,

    /** The gateway said it is ready: connected. */
    Ready,

    /** The attempt or the connection ended. */
    Lost,

    /** The app went to the background and the socket was paused, or came back. */
    Paused,
    Resumed,

    /** The sign-in's refresh began, worked or didn't. */
    RenewStart,
    Renewed,
    RenewFailed,
}

/** What the timing log hears; the connection code calls [Ops4Timing] with one line per step. */
fun interface Ops4TimingListener {
    /** [step] at [atMillis]; [tookMillis] for steps the caller measured itself (a request's round trip). */
    fun on(step: Ops4TimingEvent, atMillis: Long, tookMillis: Long?)
}

/** A step of the connection ([Ops4Step]), a request's round trip, or the first reply text after a send. */
sealed interface Ops4TimingEvent {
    data class Step(val step: Ops4Step) : Ops4TimingEvent
    data class Request(val method: String) : Ops4TimingEvent
    data object FirstText : Ops4TimingEvent
}

/**
 * The hooks the connection code calls: each is one line there, and costs a null check while the timing log is off
 * (its [listener] is set only while Settings › About › Connection timing log is on).
 */
object Ops4Timing {
    @Volatile
    var listener: Ops4TimingListener? = null

    /** The requests whose round trip is worth a line: opening a chat's history and sending a prompt. */
    val TIMED = setOf("session.resume", "prompt.submit")

    fun mark(step: Ops4Step) {
        listener?.on(Ops4TimingEvent.Step(step), getTimeMillis(), null)
    }

    /** Runs [block] (a request's wait for its answer) and, for a [TIMED] method, records how long it took. */
    inline fun <T> timed(method: String, block: () -> T): T {
        val heard = listener?.takeIf { method in TIMED } ?: return block()
        val started = getTimeMillis()
        try {
            return block()
        } finally {
            val now = getTimeMillis()
            heard.on(Ops4TimingEvent.Request(method), now, now - started)
        }
    }

    /** A gateway event arrived; the first reply text after a send is worth a line. */
    fun event(type: String) {
        val heard = listener ?: return
        if (type == "message.delta") heard.on(Ops4TimingEvent.FirstText, getTimeMillis(), null)
    }
}

@Serializable
data class Ops4TimingEntry(val atMillis: Long, val text: String)

/**
 * The connection timing log (reimplemented from the idea of Hermes HQ's PerfEvents; GPL, so no code taken): lines
 * such as "connect: ticket 412 ms, socket 690 ms, ready 120 ms, total 1222 ms (back after 312 s away)", sign-in
 * renewals, chat opens, sends and the first reply text after them, plus the user's "slow moment" marks. Only
 * timings and fixed words: no message text, no prompts, tokens, keys, addresses or host names (each line still goes
 * through [DiagnosticsLog.redact]). Kept on this device, at most [maxEntries] lines and [maxAgeMillis] old.
 */
class Ops4TimingLog(
    private val store: KeyValueStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { getTimeMillis() },
    private val maxEntries: Int = 400,
    private val maxAgeMillis: Long = 7 * 24 * 3_600_000L,
) : Ops4TimingListener {
    private val _entries = MutableStateFlow<List<Ops4TimingEntry>>(emptyList())
    val entries: StateFlow<List<Ops4TimingEntry>> = _entries.asStateFlow()
    private val writing = Mutex()
    private var loaded = false

    // The connect in progress.
    private var attemptAt: Long? = null
    private var ticketAt: Long? = null
    private var socketAt: Long? = null
    private var connectedAt: Long? = null
    private var pausedAt: Long? = null
    private var awayMillis: Long? = null
    private var renewAt: Long? = null
    private var sentAt: Long? = null

    suspend fun load() = writing.withLock {
        if (loaded) return@withLock
        loaded = true
        val read = store.get(KEY)?.let { runCatching { Json.decodeFromString<List<Ops4TimingEntry>>(it) }.getOrNull() }.orEmpty()
        _entries.update { now -> trim(read + now) }
    }

    /** Steps arrive from any thread; one coroutine turns them into lines, in order. */
    private val heard = Channel<Triple<Ops4TimingEvent, Long, Long?>>(Channel.UNLIMITED)

    init {
        scope.launch {
            for ((event, at, took) in heard) lineFor(event, at, took)?.let { add(at, it) }
        }
    }

    override fun on(step: Ops4TimingEvent, atMillis: Long, tookMillis: Long?) {
        heard.trySend(Triple(step, atMillis, tookMillis))
    }

    /** The user's "this was slow just now" mark, with how the connection stands. */
    fun markSlowMoment(connected: Boolean) {
        add(clock(), if (connected) "— slow moment marked (connected) —" else "— slow moment marked (not connected) —")
    }

    fun clear() {
        _entries.value = emptyList()
        scope.launch { writing.withLock { store.remove(KEY) } }
    }

    /** The log as text, oldest first, each line redacted once more. */
    fun exportText(): String = buildString {
        appendLine("Connection timing log: ${_entries.value.size} lines (timings only; no content, addresses or keys)")
        for (entry in _entries.value) append(DiagnosticsLog.formatTime(entry.atMillis)).append("  ").appendLine(DiagnosticsLog.redact(entry.text))
    }

    private fun lineFor(event: Ops4TimingEvent, at: Long, took: Long?): String? = when (event) {
        is Ops4TimingEvent.Request -> when (event.method) {
            "session.resume" -> "chat opened: history in ${took ?: 0} ms"
            "prompt.submit" -> {
                sentAt = at - (took ?: 0)
                "send: accepted in ${took ?: 0} ms"
            }
            else -> null
        }
        Ops4TimingEvent.FirstText -> sentAt?.let { sent ->
            sentAt = null
            "reply: first text ${at - sent} ms after the send"
        }
        is Ops4TimingEvent.Step -> stepLine(event.step, at)
    }

    private fun stepLine(step: Ops4Step, at: Long): String? = when (step) {
        Ops4Step.ConnectStart -> {
            attemptAt = at
            ticketAt = null
            socketAt = null
            null
        }
        Ops4Step.Ticket -> {
            ticketAt = at
            null
        }
        Ops4Step.Socket -> {
            socketAt = at
            null
        }
        Ops4Step.Ready -> {
            val start = attemptAt
            connectedAt = at
            attemptAt = null
            if (start == null) "connect: ready" else buildString {
                append("connect:")
                val parts = mutableListOf<String>()
                ticketAt?.let { parts += "ticket ${it - start} ms" }
                socketAt?.let { socket -> parts += "socket ${socket - (ticketAt ?: start)} ms"; parts += "ready ${at - socket} ms" }
                parts += "total ${at - start} ms"
                append(' ').append(parts.joinToString(", "))
                awayMillis?.let { append(" (back after ${it / 1000} s away)") }
                awayMillis = null
            }
        }
        Ops4Step.Lost -> {
            val up = connectedAt
            connectedAt = null
            val start = attemptAt
            attemptAt = null
            when {
                up != null -> "connection ended after ${(at - up) / 1000} s"
                start != null -> "connect failed after ${at - start} ms" + when {
                    socketAt != null -> " (waiting for ready)"
                    ticketAt != null -> " (opening the socket)"
                    else -> " (getting a ticket)"
                }
                else -> null
            }
        }
        Ops4Step.Paused -> {
            pausedAt = at
            "app in the background: connection paused"
        }
        Ops4Step.Resumed -> {
            awayMillis = pausedAt?.let { at - it }
            pausedAt = null
            null
        }
        Ops4Step.RenewStart -> {
            renewAt = at
            null
        }
        Ops4Step.Renewed, Ops4Step.RenewFailed -> {
            val took = renewAt?.let { at - it }
            renewAt = null
            (if (step == Ops4Step.Renewed) "sign-in renewed" else "sign-in renewal failed") + (took?.let { " in $it ms" } ?: "")
        }
    }

    private fun add(at: Long, text: String) {
        val entry = Ops4TimingEntry(at, DiagnosticsLog.redact(text))
        _entries.update { trim(it + entry) }
        scope.launch {
            writing.withLock { store.put(KEY, Json.encodeToString(_entries.value)) }
        }
    }

    private fun trim(entries: List<Ops4TimingEntry>): List<Ops4TimingEntry> {
        val oldest = clock() - maxAgeMillis
        return entries.filter { it.atMillis >= oldest }.takeLast(maxEntries)
    }

    companion object {
        const val KEY = "ops4.timing_log.v1"
    }
}
