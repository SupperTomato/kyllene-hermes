package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.hidden
import kotlinx.serialization.json.JsonObject

/**
 * `phone_compose`: a call, a text or an email to [to] (a number, an address, or a contact's name to look up), with the
 * text's [body] and the email's [subject]. [direct] is the agent's wish to call or send itself; it only counts when the
 * user turned that on for calls or texts (never for email).
 */
data class PhoneComposeRequest(val kind: Kind, val to: String, val body: String? = null, val subject: String? = null, val direct: Boolean? = null) {
    enum class Kind(val wire: String) { Call("call"), Sms("sms"), Email("email") }

    /** What [to] is: a phone number, an email address, or a name to look up in the contacts. */
    val recipient: Recipient
        get() = when {
            kind == Kind.Email && EMAIL.matches(to) -> Recipient.Address
            kind != Kind.Email && PHONE.matches(to) -> Recipient.Number
            else -> Recipient.Name
        }

    enum class Recipient { Number, Address, Name }

    companion object {
        private val PHONE = Regex("""^\+?[0-9][0-9 ()./-]{1,24}$""")
        private val EMAIL = Regex("""^[^\s@,;<>"]+@[^\s@,;<>"]+\.[^\s@,;<>"]+$""")
    }
}

fun parseComposeArgs(args: JsonObject): PhoneComposeRequest {
    val kind = args.tools3String("kind")?.trim()?.lowercase()?.let { wire ->
        PhoneComposeRequest.Kind.entries.firstOrNull { it.wire == wire } ?: throw PhoneToolException("kind is call, sms or email.")
    } ?: throw PhoneToolException("kind is call, sms or email.")
    val to = args.tools3String("to")?.trim()?.takeIf { it.isNotEmpty() } ?: throw PhoneToolException("to is a phone number, an email address or a contact's name.")
    if (to.length > 100 || hidden(to, newlines = false)) throw PhoneToolException("to is at most 100 characters, with nothing hidden in it.")
    val body = args.tools3String("body")?.takeIf { it.isNotBlank() }
    val subject = args.tools3String("subject")?.trim()?.takeIf { it.isNotEmpty() }
    when (kind) {
        PhoneComposeRequest.Kind.Call -> if (body != null || subject != null) throw PhoneToolException("A call has no body or subject.")
        PhoneComposeRequest.Kind.Sms -> {
            if (body == null) throw PhoneToolException("A text needs body.")
            if (body.length > MAX_SMS) throw PhoneToolException("A text is at most $MAX_SMS characters.")
            if (subject != null) throw PhoneToolException("A text has no subject.")
        }
        PhoneComposeRequest.Kind.Email -> {
            if (body != null && body.length > MAX_EMAIL) throw PhoneToolException("An email body is at most $MAX_EMAIL characters.")
            if (subject != null && (subject.length > 200 || hidden(subject, newlines = false))) throw PhoneToolException("subject is one line of at most 200 characters.")
        }
    }
    // The user reads it whole before it goes: nothing in it they couldn't see.
    if (body != null && hidden(body, newlines = true)) throw PhoneToolException("body has hidden characters in it.")
    return PhoneComposeRequest(kind, to, body, subject, args.tools3Boolean("direct"))
}

const val MAX_SMS = 1_600
const val MAX_EMAIL = 10_000

/** How a direct text ended, from the radio's reports for each part. */
enum class PhoneSmsOutcome(val wire: String) { Sent("sent"), Failed("failed"), Unconfirmed("unconfirmed") }

/**
 * The outcome of a text sent in [parts] parts from the reports received ([ok] for each that said so, false for an
 * error): failed as soon as one failed, sent once every part said sent, unconfirmed while some never said (the wait ran out).
 */
fun smsOutcome(parts: Int, reports: List<Boolean>): PhoneSmsOutcome = when {
    reports.any { !it } -> PhoneSmsOutcome.Failed
    reports.size >= parts && parts > 0 -> PhoneSmsOutcome.Sent
    else -> PhoneSmsOutcome.Unconfirmed
}
