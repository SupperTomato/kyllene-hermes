package dev.hermeskotlin.core.phone

/**
 * A simple spoken or typed phone command that runs on the phone at once, with no turn through the agent: a timer, an
 * alarm, the flashlight, the volume, a call, directions, music, an app. Anything that isn't clearly one of these goes
 * to Hermes as usual. English only, as the commands are matched word for word.
 */
sealed interface InstantCommand {
    /** A timer of [seconds] in the clock app, with an optional [label]. */
    data class Timer(val seconds: Int, val label: String? = null) : InstantCommand

    /** An alarm at [hour]:[minute] (24-hour clock) in the clock app, with an optional [label]. */
    data class Alarm(val hour: Int, val minute: Int, val label: String? = null) : InstantCommand

    /** Stops what rings: a [timer] or else an alarm. */
    data class Dismiss(val timer: Boolean) : InstantCommand

    /** The flashlight [on] or off. */
    data class Torch(val on: Boolean) : InstantCommand

    /** The media volume a step [up] or down, or to [percent], or [mute]d / unmuted. */
    data class Volume(val up: Boolean? = null, val percent: Int? = null, val mute: Boolean? = null) : InstantCommand

    /** A media key for whatever plays now. */
    data class Media(val action: MediaAction) : InstantCommand

    /** Calls [who]: a contact's name, or a [number]. */
    data class Call(val who: String, val number: Boolean) : InstantCommand

    /** Directions to [place], [walking] or driving. */
    data class Navigate(val place: String, val walking: Boolean) : InstantCommand

    /** Plays [query] in the music app. */
    data class Play(val query: String) : InstantCommand

    /** Opens the app called [name]. */
    data class OpenApp(val name: String) : InstantCommand

    enum class MediaAction { Play, Pause, Next, Previous }
}

/**
 * Runs an [InstantCommand] on this device. Returns the short confirmation to say and show, or null when it couldn't be
 * done here (no such contact, no clock app, Kyllene out of sight): then the words go to Hermes after all.
 */
interface InstantCommandRunner {
    /** Whether instant commands are switched on. */
    fun enabled(): Boolean

    suspend fun run(command: InstantCommand): String?
}

/** What a command [raw] the user said or typed asks for, or null for anything to send to Hermes. */
fun parseInstantCommand(raw: String): InstantCommand? {
    val spaced = raw.trim().replace(SPACES, " ")
    if (spaced.isEmpty() || spaced.length > MAX_LENGTH || '\n' in raw.trim()) return null
    val unfilled = FILLER.replaceFirst(spaced, "")
    val original = unfilled.replace(END_PUNCTUATION, "").trim()
    val t = original.lowercase()
    if (t.isEmpty()) return null
    // The original casing, for names and places.
    fun keep(part: String): String {
        val at = t.lastIndexOf(part)
        return if (at < 0) part else original.substring(at, at + part.length)
    }

    TIMER.matchEntire(t)?.let { m ->
        val g = m.groupValues
        val seconds = if (g[1].isNotEmpty()) {
            seconds(g[1], g[2]) + (if (g[3].isNotEmpty()) seconds(g[3], g[4]) else 0)
        } else {
            seconds(g[5], g[6])
        }
        if (seconds !in 1..MAX_TIMER_SECONDS) return null
        return InstantCommand.Timer(seconds.toInt(), g[7].takeIf { it.isNotEmpty() }?.let(::keep))
    }
    REMIND_IN.matchEntire(t)?.let { m ->
        val g = m.groupValues
        val what = (g[1].ifEmpty { g[4] }).trim()
        if (what.isEmpty()) return null
        val seconds = seconds(g[2], g[3])
        if (seconds !in 1..MAX_TIMER_SECONDS) return null
        return InstantCommand.Timer(seconds.toInt(), label(keep(what)))
    }
    REMIND_AT.matchEntire(t)?.let { m ->
        val g = m.groupValues
        val what = (g[1].ifEmpty { g[5] }).trim()
        if (what.isEmpty()) return null
        val (hour, minute) = clock(g[2], g[3], g[4]) ?: return null
        return InstantCommand.Alarm(hour, minute, label(keep(what)))
    }
    ALARM.matchEntire(t)?.let { m ->
        val g = m.groupValues
        val (hour, minute) = clock(g[1], g[2], g[3]) ?: return null
        return InstantCommand.Alarm(hour, minute)
    }
    DISMISS.matchEntire(t)?.let { m -> return InstantCommand.Dismiss(timer = m.groupValues[1].startsWith("timer")) }
    TORCH.matchEntire(t)?.let { m ->
        val state = m.groupValues[1].ifEmpty { m.groupValues[2] }
        return InstantCommand.Torch(state == "on")
    }
    VOLUME.matchEntire(t)?.let { m ->
        val g = m.groupValues
        return when {
            g[4].isNotEmpty() -> InstantCommand.Volume(percent = g[4].toInt().coerceIn(0, 100))
            g[3].isNotEmpty() -> InstantCommand.Volume(mute = g[3] == "mute")
            else -> InstantCommand.Volume(up = g[1].ifEmpty { g[2] } == "up")
        }
    }
    MEDIA.matchEntire(t)?.let { m ->
        val g = m.groupValues
        val action = when {
            g[1] == "pause" || g[1] == "stop" -> InstantCommand.MediaAction.Pause
            g[1] == "resume" || g[1] == "play" -> InstantCommand.MediaAction.Play
            g[2].isNotEmpty() -> InstantCommand.MediaAction.Next
            else -> InstantCommand.MediaAction.Previous
        }
        return InstantCommand.Media(action)
    }
    CALL.matchEntire(t)?.let { m ->
        val who = keep(m.groupValues[1]).replaceFirst(MY_THE, "").trim()
        // "call it a day", "call me back", "ring a bell": not a call.
        if (NOT_A_CALLEE.matches(who.lowercase())) return null
        if (who.isEmpty() || who.split(' ').size > MAX_NAME_WORDS) return null
        val digits = who.filterNot { it.isWhitespace() || it in "()+-." }
        return if (digits.length >= 3 && digits.all { it.isDigit() }) InstantCommand.Call(who, number = true) else InstantCommand.Call(who, number = false)
    }
    NAVIGATE.matchEntire(t)?.let { m ->
        val g = m.groupValues
        val place = keep(g[1]).trim()
        if (place.isEmpty()) return null
        val walking = g[2].let { it.startsWith("foot") || it.startsWith("walk") } || (g[2].isEmpty() && t.startsWith("walk"))
        return InstantCommand.Navigate(place, walking)
    }
    PLAY.matchEntire(t)?.let { m ->
        val what = m.groupValues[1]
        if (!NOT_MUSIC.matches(what)) return InstantCommand.Play(keep(what))
    }
    OPEN.matchEntire(t)?.let { m ->
        val name = m.groupValues[1]
        // "open the door and …", "open a new chat about the trip": not an app.
        if (" and " in name || name.split(' ').size > MAX_APP_WORDS || NOT_AN_APP.matches(name)) return null
        return InstantCommand.OpenApp(keep(name))
    }
    return null
}

/** The label is the user's own words, cut to what the clock app takes. */
private fun label(text: String): String = text.trim().take(MAX_LABEL)

/** 24-hour [hour, minute] for "7", "7:30", "7 pm", or null when it isn't a time. */
private fun clock(h: String, m: String, ampm: String): Pair<Int, Int>? {
    var hour = h.toIntOrNull() ?: return null
    val minute = if (m.isEmpty()) 0 else m.toIntOrNull() ?: return null
    if (ampm.startsWith("p") && hour < 12) hour += 12
    if (ampm.startsWith("a") && hour == 12) hour = 0
    if (ampm.isNotEmpty() && h.toInt() !in 1..12) return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour to minute
}

private fun seconds(n: String, unit: String): Long {
    val value = WORDS[n] ?: n.toDoubleOrNull() ?: return -1
    val scale = when {
        unit.startsWith("h") -> 3600
        unit.startsWith("m") -> 60
        else -> 1
    }
    return kotlin.math.round(value * scale).toLong()
}

private const val MAX_LENGTH = 160
private const val MAX_TIMER_SECONDS = 86_399L
private const val MAX_LABEL = 80
private const val MAX_NAME_WORDS = 4
private const val MAX_APP_WORDS = 3

private val SPACES = Regex("\\s+")
private val END_PUNCTUATION = Regex("[.!?]+$")
private val FILLER = Regex(
    "^(?:hey |ok |okay )?(?:hermes[,.!]?\\s+)?(?:(?:please|can you|could you|would you)[,]?\\s+)*",
    RegexOption.IGNORE_CASE,
)
private val MY_THE = Regex("^(?i)(my |the )")

private val WORDS = mapOf(
    "a" to 1.0, "an" to 1.0, "one" to 1.0, "half a" to 0.5, "half an" to 0.5, "two" to 2.0, "three" to 3.0,
    "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0,
    "eleven" to 11.0, "twelve" to 12.0, "fifteen" to 15.0, "twenty" to 20.0, "thirty" to 30.0, "forty" to 40.0,
    "forty-five" to 45.0, "forty five" to 45.0, "fifty" to 50.0, "sixty" to 60.0, "ninety" to 90.0,
)
private const val NUM =
    "(\\d+(?:\\.\\d+)?|half an?|an?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty-five|forty five|forty|fifty|sixty|ninety)"
private const val UNIT = "(second|sec|minute|min|hour|hr)s?"
private const val SMALL_UNIT = "(second|sec|minute|min)s?"

private val TIMER = Regex(
    "^(?:set |start )?(?:a |an )?(?:timer (?:for )?$NUM $UNIT(?: and $NUM $SMALL_UNIT)?|$NUM $UNIT timer)(?: (?:for|called|named) (.+))?$",
)
private val REMIND_IN = Regex("^remind me (?:to (.+?) )?in $NUM (minute|min|hour|hr)s?(?: to (.+))?$")
private val REMIND_AT = Regex("^remind me (?:to (.+?) )?at (\\d{1,2})(?:[:.](\\d{2}))? ?(am|pm|a\\.m\\.|p\\.m\\.)?(?: to (.+))?$")
private val ALARM = Regex(
    "^(?:set (?:an |the |my )?alarm (?:for |at )?|wake me (?:up )?at |alarm (?:for |at ))(\\d{1,2})(?:[:.](\\d{2}))? ?(am|pm|a\\.m\\.|p\\.m\\.)?(?: tomorrow)?$",
)
private val DISMISS = Regex("^(?:stop|dismiss|cancel|turn off|silence)(?: the| my)? (timers?|alarms?)$")
private val TORCH = Regex("^(?:turn |switch )?(on|off) (?:the |my )?(?:flashlight|torch)$|^(?:turn |switch )?(?:the |my )?(?:flashlight|torch) (on|off)$")
private val VOLUME = Regex(
    "^(?:turn (?:the )?volume (up|down)|volume (up|down)|(mute|unmute)(?: the phone| the volume| volume)?|set (?:the )?volume to (\\d{1,3})(?: ?%| percent)?)$",
)
private val MEDIA = Regex("^(pause|stop|resume|play)(?: the)?(?: music| song| playback)?$|^(next|skip)(?: song| track)?$|^(previous|last)(?: song| track)$")
private val CALL = Regex("^(?:call|phone|ring|dial) (.+?)(?: on (?:the )?(?:phone|mobile))?$")
private val NOT_A_CALLEE = Regex("(it|that|this|them|me|us|you|later|back|off|out|up|in|a |an |the end)(\\b.*)?")
private val NAVIGATE = Regex("^(?:navigate|directions|get directions|take me|drive|walk) to (.+?)(?: by (car|foot|bike|walking|driving))?$")
private val PLAY = Regex("^play (.+?)(?: on spotify| on youtube music)?$")
private val NOT_MUSIC = Regex("(music|the music|something.*|a game.*|it|it .*|that|that .*|this|this .*|again|a video.*|the video.*)")
private val OPEN = Regex("^(?:open|launch) (?:the |my )?(.+?)(?: app)?$")
private val NOT_AN_APP = Regex("(it|that|this|them|up|a .*|an .*|door.*|window.*|.*chat.*|.*file.*|.*link.*|.*page.*|.*tab.*)")
