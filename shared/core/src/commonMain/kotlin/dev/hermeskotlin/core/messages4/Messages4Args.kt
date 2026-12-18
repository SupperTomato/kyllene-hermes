package dev.hermeskotlin.core.messages4

import dev.hermeskotlin.core.phone.PhoneToolException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What the agent asked of `phone_messages`. */
sealed interface MessagesRequest {
    /** Texts holding [query] (in the text, the number or the contact's name), newest first. */
    data class Search(val query: String, val limit: Int, val days: Int) : MessagesRequest

    /** The newest texts, from [from] only when given. */
    data class Recent(val from: String?, val limit: Int, val days: Int) : MessagesRequest

    /** A draft for [to] in the messaging app; the user presses Send there. Never sent from here. */
    data class Draft(val to: String, val text: String) : MessagesRequest
}

/** Reads `phone_messages`' arguments; [maxDays] is how far back Settings lets the tool look. */
fun parseMessagesArgs(args: JsonObject, maxDays: Int): MessagesRequest {
    val days = (args.m4Int("days") ?: maxDays).also { if (it < 1) throw PhoneToolException("days is at least 1.") }.coerceAtMost(maxDays)
    val limit = args.m4Int("limit") ?: DEFAULT_MESSAGES
    if (limit !in 1..MAX_MESSAGES) throw PhoneToolException("limit is 1 to $MAX_MESSAGES.")
    return when (args.m4String("action")?.lowercase() ?: "recent") {
        "search" -> MessagesRequest.Search(args.m4Text("query", 100) ?: throw PhoneToolException("search needs a query."), limit, days)
        "recent" -> MessagesRequest.Recent(args.m4Text("from", 100), limit, days)
        "draft" -> MessagesRequest.Draft(
            args.m4Text("to", 100) ?: throw PhoneToolException("draft needs to: a number or a contact's name."),
            args.m4Text("text", MAX_DRAFT, newlines = true) ?: throw PhoneToolException("draft needs the text."),
        )
        "history" -> throw PhoneToolException("history is answered by the gateway's kept copy, which isn't on; search the phone instead.")
        else -> throw PhoneToolException("action is search, recent or draft.")
    }
}

/** What the agent asked of `phone_notifications`. */
data class NoticesRequest(val app: String?, val limit: Int, val minutes: Int)

fun parseNoticesArgs(args: JsonObject): NoticesRequest {
    val limit = args.m4Int("limit") ?: 10
    if (limit !in 1..MAX_NOTICES) throw PhoneToolException("limit is 1 to $MAX_NOTICES.")
    val minutes = args.m4Int("minutes") ?: 240
    if (minutes !in 1..MAX_NOTICE_MINUTES) throw PhoneToolException("minutes is 1 to $MAX_NOTICE_MINUTES.")
    return NoticesRequest(args.m4Text("app", 80), limit, minutes)
}

/** What the agent asked of `phone_otp_reveal`: the newest code, for [purpose], from [from] when given. */
data class OtpRevealRequest(val purpose: String, val from: String?, val minutes: Int)

fun parseOtpRevealArgs(args: JsonObject): OtpRevealRequest {
    val purpose = args.m4Text("purpose", 200) ?: throw PhoneToolException("purpose is needed: say what the code is for; the user sees it.")
    val minutes = args.m4Int("minutes") ?: 10
    if (minutes !in 1..30) throw PhoneToolException("minutes is 1 to 30.")
    return OtpRevealRequest(purpose, args.m4Text("from", 80), minutes)
}

const val DEFAULT_MESSAGES = 10
const val MAX_MESSAGES = 50
const val MAX_DRAFT = 1600
const val MAX_NOTICES = 30
const val MAX_NOTICE_MINUTES = 24 * 60

internal fun JsonObject.m4String(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

internal fun JsonObject.m4Int(name: String): Int? {
    val p = this[name] as? JsonPrimitive ?: return null
    return p.contentOrNull?.toIntOrNull() ?: throw PhoneToolException("$name is a whole number.")
}

/** A string argument, trimmed, null when blank; refused when longer than [max] or hiding characters. */
internal fun JsonObject.m4Text(name: String, max: Int, newlines: Boolean = false): String? {
    val t = m4String(name)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (t.length > max) throw PhoneToolException("$name is at most $max characters.")
    if (messages4Hidden(t, newlines)) throw PhoneToolException("$name has hidden characters in it.")
    return t
}

/** A text message as the agent reads it: codes masked, and only facts while the text is kept from the model. */
fun messages4TextForAgent(body: String, sender: String?, textPrivate: Boolean): Pair<String, JsonObject?> =
    if (textPrivate) "" to Messages4Facts.of(body.take(MAX_TEXT_CHARS), sender) else Messages4Otp.mask(body.take(MAX_TEXT_CHARS)) to null

const val MAX_TEXT_CHARS = 2000
