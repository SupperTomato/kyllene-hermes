package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.hidden
import kotlinx.serialization.json.JsonObject

/** `phone_call_log`: the newest [limit] calls of [type] within [hours], matching [query] (a name or number) when given. */
data class PhoneCallLogRequest(val limit: Int = 10, val type: Type = Type.All, val hours: Int = DEFAULT_CALL_HOURS, val query: String? = null) {
    enum class Type(val wire: String) { All("all"), Missed("missed"), Incoming("incoming"), Outgoing("outgoing"), Rejected("rejected") }
}

fun parseCallLogArgs(args: JsonObject): PhoneCallLogRequest {
    val type = args.tools3String("type")?.trim()?.lowercase()?.let { wire ->
        PhoneCallLogRequest.Type.entries.firstOrNull { it.wire == wire }
            ?: throw PhoneToolException("type is all, missed, incoming, outgoing or rejected.")
    } ?: PhoneCallLogRequest.Type.All
    val query = args.tools3String("query")?.trim()?.takeIf { it.isNotEmpty() }?.also {
        if (it.length > 100) throw PhoneToolException("query is at most 100 characters.")
        if (hidden(it, newlines = false)) throw PhoneToolException("query has hidden characters in it.")
    }
    return PhoneCallLogRequest(
        limit = args.tools3IntIn("limit", 1..MAX_CALLS, 10),
        type = type,
        hours = args.tools3IntIn("hours", 1..MAX_CALL_HOURS, DEFAULT_CALL_HOURS),
        query = query,
    )
}

const val MAX_CALLS = 50
const val DEFAULT_CALL_HOURS = 7 * 24
const val MAX_CALL_HOURS = 30 * 24

/** The digits of a phone number with a leading +, for matching one written another way. */
fun phoneDigits(number: String): String = (if (number.trim().startsWith("+")) "+" else "") + number.filter { it.isDigit() }

/** Whether a call from [number] (shown as [name]) matches what the agent asked for: part of the name, or the number's digits. */
fun callMatches(query: String, number: String?, name: String?): Boolean {
    val q = query.trim()
    if (name != null && name.contains(q, ignoreCase = true)) return true
    val digits = q.filter { it.isDigit() }
    return digits.length >= 3 && number != null && number.filter { it.isDigit() }.contains(digits)
}
