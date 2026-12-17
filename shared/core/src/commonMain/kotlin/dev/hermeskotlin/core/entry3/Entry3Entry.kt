package dev.hermeskotlin.core.entry3

/**
 * Which gesture called the assistant up (R3-14-4), as the show's args say: the side key's (power) long press carries
 * [KEY_POWER_HOLD]; a corner swipe or the home button's hold carries [KEY_INVOCATION_TYPE] or [KEY_TRIGGERED_BY] and comes
 * as an assist gesture ([SHOW_SOURCE_ASSIST_GESTURE]). After hermes-mobile-build's AssistantSession (Apache-2.0), whose
 * keys were read off a device.
 */
enum class Entry3AssistGesture { SideKey, Other, Unknown }

/** The gesture behind a show with [argKeys] in its args bundle and [showFlags]. */
fun entry3AssistGesture(argKeys: Set<String>, showFlags: Int): Entry3AssistGesture = when {
    KEY_POWER_HOLD in argKeys -> Entry3AssistGesture.SideKey
    showFlags and SHOW_SOURCE_ASSIST_GESTURE != 0 || KEY_INVOCATION_TYPE in argKeys || KEY_TRIGGERED_BY in argKeys -> Entry3AssistGesture.Other
    // The wake phrase, the app's own reopening, a show from another app: none of the gestures.
    else -> Entry3AssistGesture.Unknown
}

/** How the panel opens for [gesture] while the per-gesture routes are [on]: listening, quietly for typing, or as before. */
enum class Entry3PanelOpening { Listening, Quiet, AsBefore }

fun entry3PanelOpening(on: Boolean, gesture: Entry3AssistGesture): Entry3PanelOpening = when {
    !on -> Entry3PanelOpening.AsBefore
    gesture == Entry3AssistGesture.SideKey -> Entry3PanelOpening.Listening
    gesture == Entry3AssistGesture.Other -> Entry3PanelOpening.Quiet
    else -> Entry3PanelOpening.AsBefore
}

const val KEY_POWER_HOLD = "power_long_press_with_assistant_hint"
const val KEY_INVOCATION_TYPE = "invocation_type"
const val KEY_TRIGGERED_BY = "triggered_by"

/** VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE. */
const val SHOW_SOURCE_ASSIST_GESTURE = 4

/**
 * One-tap actions on something shared into the app (R3-15-9, R3-17-13): each sends what was shared at once, in a new
 * chat, after its instruction. After juev/hermes's Share prompts (MIT) and Petasos's share picks (AGPL: reimplemented).
 */
enum class Entry3ShareAction(val key: String, val instruction: String) {
    Summarize("summarize", "Summarize this."),
    Related("related", "Find what relates to this in my notes, chats and connected services."),
    Task("task", "Create a task from this in the service that fits best (my task list, calendar or tracker) and give me the link."),
    Remind("remind", "Remind me about this. If it doesn't say when, ask me."),
    Watch("watch", "Watch this for changes: set up a recurring check, tell me how often it runs, and tell me when something new happens."),
    Remember("remember", "Remember this for later."),
}

/** The first message [action] sends for a share of [text] (null: files only, [files] of them). */
fun entry3ShareMessage(action: Entry3ShareAction, text: String?, files: Int): String {
    val body = text?.trim().orEmpty()
    return when {
        body.isNotEmpty() -> "${action.instruction}\n\n$body"
        files > 0 -> "${action.instruction} (${if (files == 1) "the attached file" else "the attached files"})"
        else -> action.instruction
    }
}

/** The launcher's capture shortcuts (R3-17-13): the composer starts with these words, the keyboard up. */
enum class Entry3Capture(val id: String, val start: String) {
    Remind("ea3_remind", "Remind me "),
    Watch("ea3_watch", "Watch this and tell me when it changes: "),
}

/** The `hermes://new-chat` link a capture shortcut opens (text in the composer, nothing sent). */
fun entry3CaptureLink(capture: Entry3Capture): String = "hermes://new-chat?text=" + entry3Encode(capture.start)

/** Percent-encodes [text] for a link's query, as UTF-8. */
fun entry3Encode(text: String): String = buildString {
    for (byte in text.encodeToByteArray()) {
        val c = byte.toInt() and 0xff
        val ch = c.toChar()
        if (ch.isLetterOrDigit() && c < 0x80 || ch == '-' || ch == '_' || ch == '.' || ch == '~') append(ch)
        else append('%').append(HEX[c shr 4]).append(HEX[c and 0x0f])
    }
}

private const val HEX = "0123456789ABCDEF"
