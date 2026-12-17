package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.time.Clock

/**
 * One approval answered on this device: what the agent wanted to run, how risky the gateway said it was, and what was
 * decided, when, in which chat. The gateway forgets an approval once it's answered; this keeps it to look back on
 * (an `always` grant given by voice or from the watch, say).
 */
@Serializable
data class ApprovalDecision(
    /** When it was answered, in epoch milliseconds. */
    val at: Long,
    /** The command as the gateway showed it (already redacted there). */
    val command: String,
    /** The gateway's reason for asking (`description`: the risk it saw). */
    val description: String = "",
    val toolName: String? = null,
    /** `once`, `session`, `always` or `deny` ([ApprovalChoice.wire]). */
    val choice: String,
    val chatTitle: String? = null,
    val sessionId: String? = null,
    /** The gateway's host, so a log spanning several gateways says which one asked. */
    val gateway: String? = null,
) {
    val decision: ApprovalChoice? get() = ApprovalChoice.fromWire(choice)
}

/**
 * The approvals answered on this device, newest first, kept in its own store (never in a backup: they can name paths
 * and commands) up to [MAX_ENTRIES]. Recorded as an answer goes out ([ChatSession.answer]), whichever way it came:
 * the chat, a notification, the watch or a voice reply.
 */
class ApprovalDecisionLog(private val store: KeyValueStore, private val clock: Clock = Clock.System) {

    private val lock = Mutex()
    private val _entries = MutableStateFlow<List<ApprovalDecision>>(emptyList())
    private var loaded = false

    /** What's kept, newest first; empty until [load] (or a [record]) read the store. */
    val entries: StateFlow<List<ApprovalDecision>> = _entries.asStateFlow()

    suspend fun load(): List<ApprovalDecision> = lock.withLock { read() }

    suspend fun record(
        request: InputRequest.Approval,
        choice: ApprovalChoice,
        chatTitle: String? = null,
        sessionId: String? = null,
        gateway: String? = null,
    ) = lock.withLock {
        val entry = ApprovalDecision(
            at = clock.now().toEpochMilliseconds(),
            command = request.command,
            description = request.description,
            toolName = request.toolName,
            choice = choice.wire,
            chatTitle = chatTitle?.takeIf { it.isNotBlank() },
            sessionId = sessionId,
            gateway = gateway,
        )
        val next = (listOf(entry) + read()).take(MAX_ENTRIES)
        store.put(KEY, HermesJson.encodeToString(SERIALIZER, next))
        _entries.value = next
    }

    suspend fun clear() = lock.withLock {
        store.remove(KEY)
        loaded = true
        _entries.value = emptyList()
    }

    private suspend fun read(): List<ApprovalDecision> {
        if (loaded) return _entries.value
        val kept = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()
        loaded = true
        _entries.value = kept
        return kept
    }

    companion object {
        private const val KEY = "approval_decisions_v1"
        const val MAX_ENTRIES = 500
        private val SERIALIZER = ListSerializer(ApprovalDecision.serializer())

        /** [entries] as JSON, for the history's Export. */
        fun exportJson(entries: List<ApprovalDecision>): String = HermesJson.encodeToString(SERIALIZER, entries)
    }
}
