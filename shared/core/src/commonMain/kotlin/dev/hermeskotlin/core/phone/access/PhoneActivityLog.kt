package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.time.Instant

/**
 * One thing the agent ran on the phone: [what] it was (a tool id such as `phone_calendar`, or a connector operation
 * such as `calendar.events`), [atMillis], the agent's [profile] when the gateway said, [path] it came by, and how it
 * ended. Never what it read or wrote: the log says what happened, not the data.
 */
@Serializable
data class PhoneActivity(
    val what: String,
    val atMillis: Long,
    val outcome: Outcome,
    val profile: String? = null,
    val path: Path = Path.HeraldPush,
    /** Why it was refused or failed, as the agent was told. */
    val reason: String? = null,
) {
    enum class Outcome { Done, Refused, Failed }

    enum class Path { HeraldPush, Connector }

    companion object {
        /** A herald-push call's outcome: done with a result, refused when it was switched off or not given, else failed. */
        fun outcomeOf(done: Boolean, error: String?): Outcome = when {
            done && error == null -> Outcome.Done
            error == dev.hermeskotlin.core.phone.PhoneToolsBridge.SWITCHED_OFF || error == PhoneAccessGate.NOT_FOR_AGENT ||
                error?.contains("said no") == true || error?.contains("isn't allowed") == true -> Outcome.Refused
            else -> Outcome.Failed
        }
    }
}

/**
 * The phone-tool activity log: every action and lookup the agent ran on the phone, allowed or refused, newest first,
 * kept on the phone (encrypted) up to [MAX] entries. The user reads it in Settings → Phone tools, copies it out, or
 * clears it.
 */
class PhoneActivityLog(store: KeyValueStore, scope: CoroutineScope, private val now: () -> Long = ::getTimeMillis) :
    PhoneAccessKept<List<PhoneActivity>>(store, scope, "phone.access.log.v1", ListSerializer(PhoneActivity.serializer()), emptyList()) {

    fun record(
        what: String,
        outcome: PhoneActivity.Outcome,
        profile: String? = null,
        path: PhoneActivity.Path = PhoneActivity.Path.HeraldPush,
        reason: String? = null,
    ) {
        val entry = PhoneActivity(what, now(), outcome, profile?.takeIf { it.isNotBlank() }, path, reason?.take(MAX_REASON))
        update { (listOf(entry) + it).take(MAX) }
    }

    fun clear() {
        update { emptyList() }
    }

    companion object {
        const val MAX = 500
        private const val MAX_REASON = 200

        /** The log as CSV, oldest first, for the user to keep: time (UTC), what, agent, path, outcome, reason. */
        fun csv(entries: List<PhoneActivity>): String = buildString {
            append("time,what,agent,path,outcome,reason\n")
            for (e in entries.sortedBy { it.atMillis }) {
                append(Instant.fromEpochMilliseconds(e.atMillis).toString()).append(',')
                append(cell(e.what)).append(',')
                append(cell(e.profile.orEmpty())).append(',')
                append(if (e.path == PhoneActivity.Path.Connector) "connector" else "herald-push").append(',')
                append(e.outcome.name.lowercase()).append(',')
                append(cell(e.reason.orEmpty())).append('\n')
            }
        }

        private fun cell(text: String): String {
            // A cell a spreadsheet would read as a formula is kept as text.
            val safe = if (text.firstOrNull() in setOf('=', '+', '-', '@')) "'$text" else text
            return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
    }
}
