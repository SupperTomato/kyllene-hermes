package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.hidden
import kotlinx.serialization.json.JsonObject

/** `phone_speak`: say [text] aloud ([stop] false), cutting off what this tool says now when [interrupt]; or stop. */
data class PhoneSpeakRequest(val stop: Boolean, val text: String? = null, val interrupt: Boolean = false)

fun parseSpeakArgs(args: JsonObject): PhoneSpeakRequest {
    when (val action = args.tools3String("action")?.trim()?.lowercase() ?: "say") {
        "stop" -> return PhoneSpeakRequest(stop = true)
        "say" -> Unit
        else -> throw PhoneToolException("action is say or stop, not $action.")
    }
    val text = args.tools3String("text")?.trim()?.takeIf { it.isNotEmpty() } ?: throw PhoneToolException("text is what to say.")
    if (text.length > MAX_SPEAK) throw PhoneToolException("text is at most $MAX_SPEAK characters: say something short.")
    // Read out in the room: nothing in it the user couldn't see in the activity log's reason.
    if (hidden(text, newlines = true)) throw PhoneToolException("text has hidden characters in it.")
    return PhoneSpeakRequest(stop = false, text = text, interrupt = args.tools3Boolean("interrupt") ?: false)
}

const val MAX_SPEAK = 1_000
