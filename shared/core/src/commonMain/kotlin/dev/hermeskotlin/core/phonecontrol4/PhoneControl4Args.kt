package dev.hermeskotlin.core.phonecontrol4

import dev.hermeskotlin.core.phone.PhoneToolException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** A key or a whole-screen move the agent can make. */
enum class ControlKey(val wire: String) {
    Back("back"), Home("home"), Recents("recents"), Notifications("notifications"), Enter("enter");

    companion object {
        fun of(wire: String): ControlKey? = entries.firstOrNull { it.wire == wire }
    }
}

enum class ControlDirection(val wire: String) {
    Up("up"), Down("down"), Left("left"), Right("right");

    companion object {
        fun of(wire: String): ControlDirection? = entries.firstOrNull { it.wire == wire }
    }
}

/** One step of `phone_control`, as the agent asked it. */
sealed interface ControlStep {
    /** What's on the screen now: a line per thing that says something, with where it is. */
    data class Read(val limit: Int) : ControlStep

    /** A tap (or a long press) at [x],[y], or on the thing that reads [text]. */
    data class Tap(val x: Float?, val y: Float?, val text: String?, val long: Boolean) : ControlStep

    data class Swipe(val x: Float, val y: Float, val x2: Float, val y2: Float, val durationMs: Int) : ControlStep

    /** The list on screen (the one under [x],[y] when given) moved a page. */
    data class Scroll(val direction: ControlDirection, val x: Float?, val y: Float?) : ControlStep

    /** [text] put in the field that has the cursor. Never a password field. */
    data class Type(val text: String) : ControlStep

    data class Key(val key: ControlKey) : ControlStep

    /** The screen turned on if it dimmed. Never past the lock screen: a lock ends control. */
    data object Wake : ControlStep

    /** A screenshot sent to the gateway, while Settings allows it. */
    data object Screenshot : ControlStep

    /** A pause for the screen to settle, at most [MAX_WAIT_MS]. */
    data class Wait(val ms: Int) : ControlStep

    val name: String
        get() = when (this) {
            is Read -> "read"
            is Tap -> if (long) "long_press" else "tap"
            is Swipe -> "swipe"
            is Scroll -> "scroll"
            is Type -> "type"
            is Key -> key.wire
            Wake -> "wake"
            Screenshot -> "screenshot"
            is Wait -> "wait"
        }

    /** Whether the step changes something on the phone (everything but reading, waiting and screenshots). */
    val acts: Boolean get() = this !is Read && this !is Wait && this !is Screenshot && this !is Wake
}

/** What the agent asked of `phone_control`: [steps] in order, or the end of control ([end]). */
data class ControlRequest(val steps: List<ControlStep>, val end: Boolean = false)

const val MAX_CONTROL_STEPS = 12
const val MAX_WAIT_MS = 3_000
const val MAX_TYPE_CHARS = 2_000
const val DEFAULT_READ_LINES = 60
const val MAX_READ_LINES = 200

/** Reads `phone_control`'s arguments: one `action`, or `steps`, a list of up to [MAX_CONTROL_STEPS] of them. */
fun parsePhoneControlArgs(args: JsonObject): ControlRequest {
    val steps = args["steps"]
    if (steps != null) {
        val list = steps as? JsonArray ?: throw PhoneToolException("steps must be a list of steps.")
        if (list.isEmpty()) throw PhoneToolException("steps is empty.")
        if (list.size > MAX_CONTROL_STEPS) throw PhoneToolException("steps takes at most $MAX_CONTROL_STEPS.")
        return ControlRequest(list.map { (it as? JsonObject ?: throw PhoneToolException("every step must be an object.")).let(::parseStep) })
    }
    if (args.pc4String("action")?.lowercase() == "end") return ControlRequest(emptyList(), end = true)
    return ControlRequest(listOf(parseStep(args)))
}

private const val ACTIONS =
    "action is read, tap, long_press, swipe, scroll, type, back, home, recents, notifications, enter, wake, screenshot, wait or end."

private fun parseStep(step: JsonObject): ControlStep {
    val action = step.pc4String("action")?.lowercase()?.trim() ?: "read"
    ControlKey.of(action)?.let { return ControlStep.Key(it) }
    return when (action) {
        "read" -> ControlStep.Read(
            (step.pc4Int("limit") ?: DEFAULT_READ_LINES).also { if (it !in 1..MAX_READ_LINES) throw PhoneToolException("limit is 1 to $MAX_READ_LINES.") },
        )
        "tap", "long_press" -> {
            val x = step.pc4Coordinate("x")
            val y = step.pc4Coordinate("y")
            val text = step.pc4String("text")?.trim()?.takeIf { it.isNotEmpty() }?.take(200)
            if ((x == null || y == null) && text == null) throw PhoneToolException("$action needs x and y, or the text of what to tap.")
            ControlStep.Tap(x.takeIf { y != null }, y.takeIf { x != null }, text, long = action == "long_press")
        }
        "swipe" -> ControlStep.Swipe(
            step.pc4Coordinate("x") ?: throw PhoneToolException("swipe needs x."),
            step.pc4Coordinate("y") ?: throw PhoneToolException("swipe needs y."),
            step.pc4Coordinate("x2") ?: throw PhoneToolException("swipe needs x2."),
            step.pc4Coordinate("y2") ?: throw PhoneToolException("swipe needs y2."),
            (step.pc4Int("duration_ms") ?: 300).coerceIn(100, 2_000),
        )
        "scroll" -> ControlStep.Scroll(
            step.pc4String("direction")?.lowercase()?.let { ControlDirection.of(it) ?: throw PhoneToolException("direction is up, down, left or right.") }
                ?: ControlDirection.Down,
            step.pc4Coordinate("x"), step.pc4Coordinate("y"),
        )
        "type" -> {
            val text = step.pc4String("text") ?: throw PhoneToolException("type needs the text.")
            if (text.length > MAX_TYPE_CHARS) throw PhoneToolException("type takes at most $MAX_TYPE_CHARS characters.")
            ControlStep.Type(text)
        }
        "wake" -> ControlStep.Wake
        "screenshot" -> ControlStep.Screenshot
        "wait" -> ControlStep.Wait((step.pc4Int("ms") ?: 1_000).coerceIn(0, MAX_WAIT_MS))
        "end" -> throw PhoneToolException("end can't be a step: send it alone.")
        else -> throw PhoneToolException(ACTIONS)
    }
}

internal fun JsonObject.pc4String(name: String): String? {
    val value = this[name] ?: return null
    if (value !is JsonPrimitive) throw PhoneToolException("$name must be text.")
    return value.contentOrNull
}

internal fun JsonObject.pc4Int(name: String): Int? {
    val value = this[name] ?: return null
    if (value !is JsonPrimitive || value.booleanOrNull != null) throw PhoneToolException("$name must be a whole number.")
    val number = value.doubleOrNull ?: value.contentOrNull?.trim()?.toDoubleOrNull() ?: throw PhoneToolException("$name must be a whole number.")
    if (number != kotlin.math.floor(number) || number > Int.MAX_VALUE || number < Int.MIN_VALUE) throw PhoneToolException("$name must be a whole number.")
    return number.toInt()
}

/** A point on the screen in pixels: never negative, never past any screen there is. */
internal fun JsonObject.pc4Coordinate(name: String): Float? {
    val value = this[name] ?: return null
    if (value !is JsonPrimitive || value.booleanOrNull != null) throw PhoneToolException("$name must be a number of pixels.")
    val number = value.doubleOrNull ?: value.contentOrNull?.trim()?.toDoubleOrNull() ?: throw PhoneToolException("$name must be a number of pixels.")
    if (number.isNaN() || number < 0 || number > MAX_PIXEL) throw PhoneToolException("$name must be on the screen.")
    return number.toFloat()
}

private const val MAX_PIXEL = 20_000.0
