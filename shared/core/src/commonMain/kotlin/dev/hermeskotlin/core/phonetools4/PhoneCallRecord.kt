package dev.hermeskotlin.core.phonetools4

import dev.hermeskotlin.core.approvals3.EmergencyStop
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import dev.hermeskotlin.core.phone.access.PhoneAccessGate
import dev.hermeskotlin.core.phone.access.PhoneActivity
import dev.hermeskotlin.core.phone.access.PhoneActivityLog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The record of every phone-tool call (round 4, phonetools4 [R4-1-13]): what the agent asked, when, and whether it ran,
 * the user said no, or a setting blocked it. Written at the one place every herald-push phone tool passes
 * (PhoneToolsBridge.handle, and its switch-off and emergency-stop refusals), so a tool added later is recorded with no
 * work of its own. It goes into [PhoneActivityLog]: on the phone only (encrypted, out of backups and exports), capped
 * in size and age, shown and cleared in Settings › Phone tools › Activity, never sent anywhere. It records and
 * changes no outcome.
 */
object PhoneCallRecord {
    /** The whole "what was asked" line, at most. */
    const val MAX_ASKED = 200

    /** One argument's value, at most. */
    const val MAX_VALUE = 40

    /**
     * Arguments whose values are the agent's free text or a secret: the record keeps that they were given, never what
     * they said (a message's words, a code, a search query, the lines written on the board).
     */
    val HIDDEN_VALUES: Set<String> = setOf(
        "text", "body", "message", "content", "lines", "line", "note", "notes", "query", "contains", "purpose",
        "code", "otp", "password", "secret", "token", "subject", "details", "reason", "words", "prompt", "html", "answer",
    )

    /** The argument that says which of a tool's actions was asked, shown first. */
    private val ACTION_KEYS = listOf("action", "op", "kind", "mode")

    /** Writes one call into [log]: herald-push [tool] id, its [args], the agent's [profile] and how it ended. */
    fun write(log: PhoneActivityLog?, tool: String, args: JsonObject?, profile: String?, done: Boolean, error: String?) {
        log ?: return
        val by = refusedBy(done, error)
        val outcome = if (by != null) PhoneActivity.Outcome.Refused else PhoneActivity.outcomeOf(done, error)
        log.record(tool, outcome, profile, reason = error, asked = args?.let(::asked), refusedBy = by)
    }

    /**
     * Who stopped a call that didn't run: the user, by saying no or cancelling on the phone; a setting (a tool or
     * permission switched off, not given to this agent, the emergency stop, a power not armed). Null when it ran, or
     * failed for another reason (no answer in time, the phone couldn't).
     */
    fun refusedBy(done: Boolean, error: String?): PhoneActivity.RefusedBy? {
        if (error == null) return null
        val e = error.lowercase()
        return when {
            USER_SAID.any { it in e } -> PhoneActivity.RefusedBy.User
            error == PhoneToolsBridge.SWITCHED_OFF || error == PhoneAccessGate.NOT_FOR_AGENT || error == EmergencyStop.REFUSAL ||
                SETTING_SAID.any { it in e } -> PhoneActivity.RefusedBy.Setting
            else -> null
        }
    }

    /** What the tools say when the user refused on the phone ("The user said no on the phone."). */
    private val USER_SAID = listOf("said no", "cancelled it", "declined", "user refused", "user dismissed")

    /** What the tools say when a setting or a missing permission held the call back. */
    private val SETTING_SAID = listOf(
        "isn't allowed", "is not allowed", "may not", "hasn't allowed", "has not allowed", "turned this tool off",
        "hasn't shared", "has no notification access", "not armed", "emergency stop", "switched off", "theft code",
    )

    /**
     * What the agent asked, in one short line: the action first, then each argument by name, sorted, with its value
     * cut short. Free text and secrets ([HIDDEN_VALUES]) show as `name=…`; lists as their size. Never more than
     * [MAX_ASKED] characters, with no line breaks or control characters.
     */
    fun asked(args: JsonObject): String? {
        if (args.isEmpty()) return null
        val action = ACTION_KEYS.firstNotNullOfOrNull { key -> (args[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { key to it } }
        val parts = mutableListOf<String>()
        action?.let { (_, value) -> parts += clean(value).take(MAX_VALUE) }
        for (name in args.keys.sorted()) {
            if (name == action?.first) continue
            parts += "${clean(name).take(MAX_VALUE)}=${shown(name, args.getValue(name))}"
        }
        val line = parts.joinToString(" ").trim()
        return line.ifEmpty { null }?.let { if (it.length > MAX_ASKED) it.take(MAX_ASKED - 1) + "…" else it }
    }

    private fun shown(name: String, value: JsonElement): String = when {
        name.lowercase() in HIDDEN_VALUES -> "…"
        value is JsonNull -> "null"
        value is JsonPrimitive -> {
            val text = clean(value.content)
            if (text.length > MAX_VALUE) text.take(MAX_VALUE - 1) + "…" else text
        }
        value is JsonArray -> "[${value.size}]"
        else -> "{…}"
    }

    /** One line of plain text: control and direction characters out, runs of spaces to one. */
    internal fun clean(text: String): String = buildString {
        for (c in text) {
            when {
                c == '\n' || c == '\r' || c == '\t' -> append(' ')
                c.isISOControl() || c in '\u200B'..'\u200F' || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' -> Unit
                else -> append(c)
            }
        }
    }.replace(Regex(" {2,}"), " ").trim()
}
