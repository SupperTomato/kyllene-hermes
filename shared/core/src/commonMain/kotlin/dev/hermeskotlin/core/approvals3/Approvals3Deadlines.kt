package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.chat.InputRequest
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * How long Hermes waits on an answer before it moves on by itself: an approval is denied after `approvals.timeout`
 * (300 s by default, approval/context.py `_get_approval_timeout`), a question skipped after `clarify.timeout`, else
 * `agent.clarify_timeout` (90 s by default, approval/clarify_gateway.py `resolve_clarify_timeout`). Zero or less means
 * no limit: then null.
 */
data class Approvals3Timeouts(val approvalSeconds: Long? = DEFAULT_APPROVAL_SECONDS, val clarifySeconds: Long? = DEFAULT_CLARIFY_SECONDS) {
    companion object {
        const val DEFAULT_APPROVAL_SECONDS = 300L
        const val DEFAULT_CLARIFY_SECONDS = 90L

        /** From the whole `GET /api/config` document; Hermes's defaults where a value is missing or unreadable. */
        fun fromConfig(root: JsonObject?): Approvals3Timeouts {
            val approvals = root?.get("approvals") as? JsonObject
            val clarify = root?.get("clarify") as? JsonObject
            val agent = root?.get("agent") as? JsonObject
            val approval = seconds(approvals?.get("timeout")) ?: DEFAULT_APPROVAL_SECONDS
            val question = seconds(clarify?.get("timeout")) ?: seconds(agent?.get("clarify_timeout")) ?: DEFAULT_CLARIFY_SECONDS
            return Approvals3Timeouts(approval.takeIf { it > 0 }, question.takeIf { it > 0 })
        }

        private fun seconds(value: JsonElement?): Long? {
            val primitive = value as? JsonPrimitive ?: return null
            return (primitive.doubleOrNull ?: primitive.content.trim().toDoubleOrNull())?.toLong()
        }
    }
}

/**
 * When each waiting approval or question will be answered by Hermes itself: the time this phone first saw it plus the
 * gateway's timeout (Hermes sends no deadline; a pending-controls prompt's own `timeout_s` wins when it has one).
 * Arrival times are kept for the life of the app, by request id, so a card shown again keeps counting from when it
 * came. Only approvals and questions have a deadline.
 */
class Approvals3DeadlineClock(private val now: () -> Long = { getTimeMillis() }) {
    private val arrivals = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val _timeouts = MutableStateFlow(Approvals3Timeouts())

    /** The timeouts read from the gateway in use; Hermes's defaults until it answers. */
    val timeouts: StateFlow<Approvals3Timeouts> = _timeouts.asStateFlow()

    fun setTimeouts(timeouts: Approvals3Timeouts) {
        _timeouts.value = timeouts
    }

    /** Stamps [requestId] as seen now, unless it was seen before; returns when it was first seen. */
    fun seen(requestId: String, at: Long = now()): Long {
        arrivals.value[requestId]?.let { return it }
        arrivals.update { if (requestId in it) it else (it + (requestId to at)).trimmed() }
        return arrivals.value[requestId] ?: at
    }

    /** Forgets an answered or withdrawn request. */
    fun forget(requestId: String) = arrivals.update { it - requestId }

    /** When Hermes answers [request] by itself (epoch ms), or null when it never does. Stamps it as seen. */
    fun deadline(request: InputRequest): Long? {
        val seconds = Approvals3Deadline.timeoutSeconds(request, _timeouts.value) ?: return null
        return seen(request.id) + seconds * 1_000
    }

    fun nowMillis(): Long = now()

    private fun Map<String, Long>.trimmed(): Map<String, Long> =
        if (size <= MAX_KEPT) this else entries.sortedBy { it.value }.drop(size - MAX_KEPT).associate { it.key to it.value }

    private companion object {
        const val MAX_KEPT = 500
    }
}

/** The pure rules of the deadline: which timeout applies, the countdown's words, and when the reminder goes. */
object Approvals3Deadline {
    /** Two minutes before the deadline, as the reminder lands. */
    const val REMINDER_BEFORE_MS = 120_000L

    /** A reminder that would come this soon after now is skipped: it would land on top of the first notice. */
    const val REMINDER_MIN_LEAD_MS = 20_000L

    /** The timeout for [request] in seconds, or null when it has none (a password, a login, no limit set). */
    fun timeoutSeconds(request: InputRequest, timeouts: Approvals3Timeouts): Long? = when (request) {
        is InputRequest.Approval -> request.timeoutSeconds ?: timeouts.approvalSeconds
        is InputRequest.Clarify -> request.timeoutSeconds ?: timeouts.clarifySeconds
        else -> null
    }?.takeIf { it > 0 }

    /** When to remind about an approval due at [deadline], or null for no reminder. */
    fun reminderAt(deadline: Long?, now: Long): Long? {
        if (deadline == null) return null
        val at = deadline - REMINDER_BEFORE_MS
        return at.takeIf { it - now >= REMINDER_MIN_LEAD_MS }
    }

    /** What's left until [deadline] at [now], as `m:ss` (or `h:mm:ss`); null once it's passed. */
    fun remainingText(deadline: Long, now: Long): String? {
        val left = deadline - now
        if (left <= 0) return null
        val total = (left + 999) / 1_000
        val hours = total / 3_600
        val minutes = (total % 3_600) / 60
        val seconds = total % 60
        return if (hours > 0) {
            "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
        } else {
            "$minutes:${seconds.toString().padStart(2, '0')}"
        }
    }
}
