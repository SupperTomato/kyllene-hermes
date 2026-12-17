package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.Approvals3Confirm
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** How a call the agent placed ended, as the recent calls list shows it. */
@Serializable
enum class AgentCallLogOutcome { Answered, Declined, Missed, Busy, Quiet }

/** One call the agent placed to this phone. */
@Serializable
data class AgentCallLogEntry(
    val id: String,
    val at: Long,
    /** The bot or chat that called, as the ring said it. */
    val caller: String,
    val reason: String,
    val outcome: AgentCallLogOutcome,
    /** The chat the call was for, to call back into. */
    val chatId: String? = null,
    val gateway: String? = null,
    val profile: String? = null,
    /** What was said with a Decline. */
    val note: String? = null,
)

/**
 * The calls the agent placed, newest first (the last [MAX]): Settings › Approvals and calls › Recent calls, and what a
 * missed call's notification is made of. Kept on this device only.
 */
class AgentCallsLog(private val store: KeyValueStore, private val now: () -> Long = { getTimeMillis() }) {
    private val _entries = MutableStateFlow<List<AgentCallLogEntry>>(emptyList())
    val entries: StateFlow<List<AgentCallLogEntry>> = _entries.asStateFlow()
    private val lock = Mutex()
    private var loaded = false

    suspend fun load() = lock.withLock { loadLocked() }

    private suspend fun loadLocked() {
        if (loaded) return
        loaded = true
        val saved = runCatching { store.get(KEY)?.let { HermesJson.decodeFromString(ListSerializer(AgentCallLogEntry.serializer()), it) } }.getOrNull()
        if (saved != null) _entries.value = saved
    }

    suspend fun record(entry: AgentCallLogEntry) = lock.withLock {
        loadLocked()
        val next = (listOf(entry.copy(at = if (entry.at > 0) entry.at else now())) + _entries.value.filter { it.id != entry.id }).take(MAX)
        _entries.value = next
        runCatching { store.put(KEY, HermesJson.encodeToString(ListSerializer(AgentCallLogEntry.serializer()), next)) }
    }

    suspend fun clear() = lock.withLock {
        _entries.value = emptyList()
        runCatching { store.remove(KEY) }
    }

    companion object {
        const val KEY = "approvals3.agentCalls.v1"
        const val MAX = 30
    }
}

/** The quick notes a call from the agent can be declined with, and the check of a typed one. */
object AgentCallDeclineNote {
    /** The longest note: one line, as a call's decline offers. */
    const val MAX = 60

    /** The quick notes in the agent's language (English), by the chip's key. */
    val QUICK: Map<String, String> = linkedMapOf(
        "busy" to "Busy right now.",
        "outside" to "I'm outside and can't talk.",
        "text" to "Let's text instead.",
    )

    /** A typed note made one line and trimmed; null when it's empty or longer than [MAX]. */
    fun check(text: String): String? {
        val note = text.replace(CONTROL, " ").replace(SPACES, " ").trim()
        if (note.isEmpty() || note.length > MAX) return null
        return note
    }

    /** What the chat is told when an approval or a question's call is declined with [note]. */
    fun forChat(note: String): String = "I declined your call: $note"

    private val CONTROL = Regex("[\\u0000-\\u001f\\u007f]+")
    private val SPACES = Regex("\\s+")
}

/** "Ring me when it's done" after a call. */
object AgentCallRingMe {
    /** Sent as the user's message; the agent decides when to call (with its call tool). */
    const val TEXT = "Please carry on with what we talked about, and ring me when it's done."

    /** Offered only after a call that was on the line and ended normally, in a chat whose agent can ring this phone. */
    fun canAsk(connected: Boolean, endedNormally: Boolean, agentCanRing: Boolean, hasChat: Boolean): Boolean =
        connected && endedNormally && agentCanRing && hasChat
}

/** A missed call's line: the reason, cut to a short preview. */
object AgentCallMissed {
    const val PREVIEW = 48

    fun preview(reason: String): String {
        val one = reason.replace(Regex("\\s+"), " ").trim()
        return if (one.length <= PREVIEW) one else one.take(PREVIEW - 1).trimEnd() + "…"
    }
}

/** Which ringtone a call from [profile] rings with: its bot's own, else the one for all calls, else the phone's (null). */
object AgentCallRingtones {
    fun toneFor(profile: String?, perBot: Map<String, String>, all: String?): String? =
        profile?.let { perBot[it] }?.takeIf { it.isNotBlank() } ?: all?.takeIf { it.isNotBlank() }

    /** A notification channel per ringtone: Android fixes a channel's sound once it's made. */
    fun channelId(tone: String?): String? = tone?.let { "approvals3_calls_" + it.hashCode().toUInt().toString(16) }
}

/**
 * When an Allow asks for the fingerprint, face or screen lock first ([Approvals3Confirm]). Deny never asks. [confirmed]
 * holds the chats (their live session ids) already confirmed once, for [Approvals3Confirm.FirstInChat].
 */
object Approvals3ConfirmPolicy {
    fun needs(mode: Approvals3Confirm, choice: ApprovalChoice, chat: String?, confirmed: Set<String>): Boolean = when {
        choice == ApprovalChoice.Deny -> false
        mode == Approvals3Confirm.Off -> false
        mode == Approvals3Confirm.EveryAllow -> true
        else -> chat == null || chat !in confirmed
    }

    /** Turning approvals Off asks too, unless the check is off. */
    fun needsForApprovalsOff(mode: Approvals3Confirm): Boolean = mode != Approvals3Confirm.Off
}
