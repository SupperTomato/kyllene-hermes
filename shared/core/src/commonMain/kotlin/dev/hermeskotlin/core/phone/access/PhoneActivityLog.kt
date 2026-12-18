package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    /** What the agent asked, in one short line with free text left out (phonetools4 PhoneCallRecord.asked). */
    val asked: String? = null,
    /** Who held a refused call back: the user on the phone, or a setting (phonetools4 PhoneCallRecord.refusedBy). */
    val refusedBy: RefusedBy? = null,
) {
    enum class Outcome { Done, Refused, Failed }

    enum class RefusedBy { User, Setting }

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
 * kept on the phone (encrypted) up to [MAX] entries and [MAX_AGE_MS] old. The user reads it in Settings → Phone tools,
 * copies it out, or clears it.
 */
class PhoneActivityLog(store: KeyValueStore, scope: CoroutineScope, private val now: () -> Long = ::getTimeMillis) :
    PhoneAccessKept<List<PhoneActivity>>(store, scope, "phone.access.log.v1", ListSerializer(PhoneActivity.serializer()), emptyList()) {

    init {
        // Entries past their age go once the stored copy is read, not only when the next call is written.
        scope.launch {
            loaded.first { it }
            if (value.value.any { it.atMillis < now() - MAX_AGE_MS }) update { kept(it) }
        }
    }

    fun record(
        what: String,
        outcome: PhoneActivity.Outcome,
        profile: String? = null,
        path: PhoneActivity.Path = PhoneActivity.Path.HeraldPush,
        reason: String? = null,
        asked: String? = null,
        refusedBy: PhoneActivity.RefusedBy? = null,
    ) {
        val entry = PhoneActivity(what, now(), outcome, profile?.takeIf { it.isNotBlank() }, path, reason?.take(MAX_REASON),
            asked?.take(MAX_ASKED), refusedBy)
        update { kept(listOf(entry) + it) }
    }

    /** The newest [MAX], none older than [MAX_AGE_MS]. */
    private fun kept(entries: List<PhoneActivity>): List<PhoneActivity> {
        val oldest = now() - MAX_AGE_MS
        return entries.filter { it.atMillis >= oldest }.take(MAX)
    }

    fun clear() {
        update { emptyList() }
    }

    companion object {
        const val MAX = 500

        /** How long an entry is kept: 90 days. */
        const val MAX_AGE_MS = 90L * 24 * 60 * 60 * 1000
        private const val MAX_REASON = 200
        private const val MAX_ASKED = 200

        /** The log as CSV, oldest first, for the user to keep: time (UTC), what, agent, path, outcome, reason, asked, by. */
        fun csv(entries: List<PhoneActivity>): String = buildString {
            append("time,what,agent,path,outcome,reason,asked,refused_by\n")
            for (e in entries.sortedBy { it.atMillis }) {
                append(Instant.fromEpochMilliseconds(e.atMillis).toString()).append(',')
                append(cell(e.what)).append(',')
                append(cell(e.profile.orEmpty())).append(',')
                append(if (e.path == PhoneActivity.Path.Connector) "connector" else "herald-push").append(',')
                append(e.outcome.name.lowercase()).append(',')
                append(cell(e.reason.orEmpty())).append(',')
                append(cell(e.asked.orEmpty())).append(',')
                append(e.refusedBy?.name?.lowercase().orEmpty()).append('\n')
            }
        }

        private fun cell(text: String): String {
            // A cell a spreadsheet would read as a formula is kept as text.
            val safe = if (text.firstOrNull() in setOf('=', '+', '-', '@')) "'$text" else text
            return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
    }
}
