package dev.hermeskotlin.core.composer3

/**
 * The device's clock as the schedule parser reads it: the local day ([epochDay], days since 1970-01-01), the time,
 * and the zone's offset from UTC in minutes (for a one-off's exact time).
 */
data class Composer3Clock(val epochDay: Long, val hour: Int, val minute: Int, val offsetMinutes: Int) {
    val dayOfWeek: Int get() = composer3DayOfWeek(epochDay)
}

/** 1 Monday … 7 Sunday; 1970-01-01 was a Thursday. */
fun composer3DayOfWeek(epochDay: Long): Int = (((epochDay + 3) % 7 + 7) % 7).toInt() + 1

/** A calendar date for [epochDay] (proleptic Gregorian; Howard Hinnant's civil_from_days). */
fun composer3Date(epochDay: Long): Triple<Int, Int, Int> {
    val z = epochDay + 719_468
    val era = (if (z >= 0) z else z - 146_096) / 146_097
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val day = (doy - (153 * mp + 2) / 5 + 1).toInt()
    val month = (if (mp < 10) mp + 3 else mp - 9).toInt()
    val year = (yoe + era * 400 + if (month <= 2) 1 else 0).toInt()
    return Triple(year, month, day)
}

/** When a scheduled job runs. */
sealed interface Composer3When {
    /** Once, on local day [epochDay] at [hour]:[minute]. */
    data class Once(val epochDay: Long, val hour: Int, val minute: Int) : Composer3When

    /** Every [minutes], starting now. */
    data class Every(val minutes: Int) : Composer3When

    /** On [days] (1 Monday … 7 Sunday) at [hour]:[minute]; all seven is every day. */
    data class Days(val days: Set<Int>, val hour: Int, val minute: Int) : Composer3When {
        val daily: Boolean get() = days.size == 7
        val weekdays: Boolean get() = days == setOf(1, 2, 3, 4, 5)
        val weekends: Boolean get() = days == setOf(6, 7)
    }
}

/**
 * What the gateway's cron parser takes for [this] (cron/jobs.py `parse_schedule`): an ISO time with the device's
 * [offsetMinutes] for a one-off, `every 2h` for an interval, a 5-field cron line for days.
 */
fun Composer3When.gatewaySchedule(offsetMinutes: Int): String = when (this) {
    is Composer3When.Once -> {
        val (y, m, d) = composer3Date(epochDay)
        val sign = if (offsetMinutes < 0) '-' else '+'
        val off = kotlin.math.abs(offsetMinutes)
        "${pad(y, 4)}-${pad(m)}-${pad(d)}T${pad(hour)}:${pad(minute)}:00$sign${pad(off / 60)}:${pad(off % 60)}"
    }
    is Composer3When.Every -> when {
        minutes % 1_440 == 0 -> "every ${minutes / 1_440}d"
        minutes % 60 == 0 -> "every ${minutes / 60}h"
        else -> "every ${minutes}m"
    }
    is Composer3When.Days -> {
        val dow = if (daily) "*" else days.sorted().joinToString(",") { (it % 7).toString() }
        "$minute $hour * * $dow"
    }
}

private fun pad(n: Int, width: Int = 2) = n.toString().padStart(width, '0')

/**
 * A message read as a scheduling request: [whenAt] it runs, the [task] in the user's words (may be blank, to fill in),
 * and whether it was a [reminder] ("remind me…"), which runs as a reminder rather than as a task.
 */
data class Composer3ScheduleIntent(val whenAt: Composer3When, val task: String, val reminder: Boolean) {
    /** What each run asks the agent. A reminder only has to be said back. */
    val prompt: String
        get() = if (reminder) "Reminder for the user: ${task.ifBlank { "(no text)" }}. Reply with just the reminder, in one short line." else task

    /** The job's name in the Scheduled list. */
    val name: String get() = (if (reminder) "Reminder: " else "") + task.lineSequence().firstOrNull().orEmpty().take(60)
}

/**
 * Reads scheduling phrases in English ("remind me to call the dentist tomorrow at 10am", "every weekday at 9 check
 * the build", "in 20 minutes remind me…", "every 2 hours check the disk"), the way bhargavmehta01/petasos's composer
 * does (behaviour only, written afresh). Null when the message isn't one: it must start with a reminder or schedule
 * verb, or a repeat ("every…", "daily…"), or name a repeat and a clock time, and it must say when.
 */
object Composer3SchedulePhrases {
    private const val DAY = "(mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)"
    private const val NUM = "(\\d+|a|an|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty-five|other)"
    private val REMIND = Regex("^(?:please\\s+|hey\\s+)?(?:remind me|set (?:a|an) (?:reminder|alarm))\\b")
    private val SCHEDULE = Regex("^(?:please\\s+)?(?:schedule|set up|create a (?:job|task|routine))\\b")
    private val RECURRING_START = Regex("^(?:every|each|daily|hourly|weekly|weekdays|on weekdays)\\b")
    private val RECURRING_ANY = Regex("\\b(?:every|each|daily|hourly|weekly)\\b")
    private val CLOCK_ANY = Regex("\\b(?:at|@)\\s*\\d{1,2}(?:[:.]\\d{2})?\\s*(?:am|pm)?\\b|\\b\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)\\b|\\bnoon\\b|\\bmidnight\\b")
    private val LEAD = Regex(
        "^(?:please\\s+|hey\\s+)?(?:remind me(?:\\s+(?:to|that|about|of))?|set (?:a|an) (?:reminder|alarm)(?:\\s+(?:to|for))?|" +
            "schedule(?:\\s+(?:a|an))?|set up(?:\\s+(?:a|an))?|create a (?:job|task|routine)(?:\\s+(?:to|that))?)\\s*",
    )

    fun parse(text: String, now: Composer3Clock): Composer3ScheduleIntent? {
        val raw = text.trim()
        if (raw.isEmpty() || raw.length > 600 || raw.startsWith("/")) return null
        val w = Work(raw)
        val remind = REMIND.containsMatchIn(w.lower)
        val verb = remind || SCHEDULE.containsMatchIn(w.lower)
        if (!verb && !RECURRING_START.containsMatchIn(w.lower) &&
            !(RECURRING_ANY.containsMatchIn(w.lower) && CLOCK_ANY.containsMatchIn(w.lower))
        ) return null

        var interval: Int? = null
        var days: Set<Int>? = null
        var partHour: Int? = null
        w.take("\\bevery\\s+$NUM\\s*(minutes?|mins?|hours?|hrs?|h|days?|weeks?)\\b")?.let { m ->
            val n = number(m.groupValues[1]) ?: return@let
            interval = n * unitMinutes(m.groupValues[2])
        }
        if (interval == null) w.take("\\b(?:every\\s+(minute|hour)|(hourly))\\b")?.let { m ->
            interval = if (m.groupValues[1] == "minute") 1 else 60
        }
        if (interval == null) {
            if (w.take("\\b(?:every\\s+weekdays?|on\\s+weekdays|weekdays)\\b") != null) days = setOf(1, 2, 3, 4, 5)
            else if (w.take("\\b(?:every\\s+weekends?|on\\s+weekends|weekends)\\b") != null) days = setOf(6, 7)
        }
        if (interval == null && days == null) {
            w.take("\\b(?:every|each)\\s+$DAY((?:\\s*(?:,|and|&)\\s*$DAY)*)\\b")?.let { m -> days = dayList(m.value) }
                ?: w.take("\\bon\\s+${DAY}s((?:\\s*(?:,|and|&)\\s*${DAY}s?)*)\\b")?.let { m -> days = dayList(m.value) }
        }
        if (interval == null && days == null) {
            w.take("\\b(?:every\\s*day|daily|each\\s+day|every\\s+(morning|afternoon|evening|night)|each\\s+(morning|afternoon|evening|night))\\b")?.let { m ->
                days = (1..7).toSet()
                partHour = partOfDay(m.groupValues[1].ifEmpty { m.groupValues[2] })
            }
        }
        if (interval == null && days == null && w.take("\\b(?:every\\s+week|weekly)\\b") != null) days = setOf(now.dayOfWeek)

        // The clock: "at 9", "at 9:30pm", "6pm", "18:00", noon, midnight.
        var hour: Int? = null
        var minute = 0
        var ampm: String? = null
        val at = w.take("\\b(?:at|@)\\s*(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?(?![\\w])")
            ?: w.take("\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)(?![\\w])")
            ?: w.take("\\b(\\d{1,2}):(\\d{2})()\\b")
        if (at != null) {
            hour = at.groupValues[1].toIntOrNull()
            minute = at.groupValues[2].toIntOrNull() ?: 0
            ampm = at.groupValues[3].replace(".", "").ifEmpty { null }
        } else if (w.take("\\b(?:at\\s+)?noon\\b") != null) {
            hour = 12
        } else if (w.take("\\b(?:at\\s+)?midnight\\b") != null) {
            hour = 0
        }
        var tonight = false
        if (w.take("\\btonight\\b") != null) { tonight = true; partHour = partHour ?: 21 }
        w.take("\\b(?:in\\s+the\\s+|this\\s+)(morning|afternoon|evening)\\b")?.let { partHour = partOfDay(it.groupValues[1]) }
            ?: w.take("\\b(morning|afternoon|evening)\\b")?.takeIf { hour == null || days != null }?.let { partHour = partOfDay(it.groupValues[1]) }
        if (hour != null) {
            var h = hour
            when (ampm) {
                "pm" -> if (h < 12) h += 12
                "am" -> if (h == 12) h = 0
                null -> if (h in 1..11 && (tonight || (partHour ?: 0) >= 12 || (h <= 6 && partHour == null))) h += 12
            }
            hour = h.takeIf { it in 0..23 && minute in 0..59 } ?: return null
        }

        // A one-off by delay: "in 20 minutes", "in an hour", "in half an hour".
        var delay: Int? = null
        if (interval == null && days == null) {
            w.take("\\bin\\s+half\\s+an?\\s+hour\\b")?.let { delay = 30 }
                ?: w.take("\\bin\\s+$NUM\\s*(minutes?|mins?|hours?|hrs?|days?|weeks?)\\b")?.let { m ->
                    number(m.groupValues[1])?.let { n -> delay = n * unitMinutes(m.groupValues[2]) }
                }
        }
        // The day of a one-off.
        var dayOffset: Int? = if (tonight) 0 else null
        var namedDay = false
        if (interval == null && days == null && delay == null) {
            if (w.take("\\btomorrow\\b") != null) dayOffset = 1
            else if (w.take("\\btoday\\b") != null) dayOffset = 0
            else w.take("\\b(?:on\\s+|next\\s+|this\\s+)?$DAY\\b")?.let { m ->
                val target = dayNumber(m.groupValues[1]) ?: return@let
                dayOffset = ((target - now.dayOfWeek) + 7) % 7
                namedDay = true
            }
        }

        val whenAt: Composer3When = when {
            interval != null -> Composer3When.Every(interval!!.takeIf { it > 0 } ?: return null)
            days != null -> Composer3When.Days(days!!, hour ?: partHour ?: 9, if (hour != null) minute else 0)
            delay != null -> {
                val total = now.hour * 60 + now.minute + delay!!
                Composer3When.Once(now.epochDay + total.floorDiv(1_440), total.mod(1_440) / 60, total.mod(60))
            }
            hour != null || dayOffset != null || partHour != null -> {
                val h = hour ?: partHour ?: 9
                val min = if (hour != null) minute else 0
                var day = now.epochDay + (dayOffset ?: 0)
                val passed = day == now.epochDay && (h * 60 + min) <= (now.hour * 60 + now.minute)
                if (passed) day += if (namedDay) 7 else if (dayOffset == null) 1 else 0
                if (day == now.epochDay && (h * 60 + min) <= (now.hour * 60 + now.minute)) return null
                Composer3When.Once(day, h, min)
            }
            else -> return null
        }
        val task = w.task(LEAD)
        if (task.isBlank() && !remind) return null
        return Composer3ScheduleIntent(whenAt, task, reminder = remind)
    }

    private fun number(word: String): Int? = word.toIntOrNull() ?: when (word) {
        "a", "an", "one" -> 1
        "two", "other" -> 2
        "three" -> 3
        "four" -> 4
        "five" -> 5
        "six" -> 6
        "seven" -> 7
        "eight" -> 8
        "nine" -> 9
        "ten" -> 10
        "eleven" -> 11
        "twelve" -> 12
        "fifteen" -> 15
        "twenty" -> 20
        "thirty" -> 30
        "forty-five" -> 45
        else -> null
    }

    private fun unitMinutes(unit: String): Int = when {
        unit.startsWith("w") -> 10_080
        unit.startsWith("d") -> 1_440
        unit.startsWith("h") -> 60
        else -> 1
    }

    private fun partOfDay(word: String): Int? = when (word) {
        "morning" -> 9
        "afternoon" -> 15
        "evening" -> 18
        "night" -> 21
        else -> null
    }

    private fun dayNumber(word: String): Int? = when (word.take(2)) {
        "mo" -> 1
        "tu" -> 2
        "we" -> 3
        "th" -> 4
        "fr" -> 5
        "sa" -> 6
        "su" -> 7
        else -> null
    }

    private fun dayList(text: String): Set<Int> =
        Regex(DAY).findAll(text).mapNotNull { dayNumber(it.groupValues[1]) }.toSet()

    /** The text being read, lower-cased for matching, with what's been read blanked out of both copies. */
    private class Work(raw: String) {
        private val original = raw.toCharArray()
        var lower: String = String(CharArray(original.size) { original[it].lowercaseChar() })
            private set

        fun take(pattern: String): MatchResult? {
            val m = Regex(pattern).find(lower) ?: return null
            val chars = lower.toCharArray()
            for (i in m.range) {
                chars[i] = ' '
                original[i] = ' '
            }
            lower = String(chars)
            return m
        }

        /** What's left, as the task: the lead-in verb and leftover joining words taken off, in the user's casing. */
        fun task(lead: Regex): String {
            var t = String(original).replace(Regex("\\s+"), " ").trim()
            lead.find(t.lowercase())?.takeIf { it.range.first == 0 }?.let { t = t.substring(it.range.last + 1) }
            repeat(3) {
                t = t.trim().trim(',', ';', ':', '.', '!', '-')
                    .replace(Regex("^(?:to|at|on|and|then|that|about|,)\\s+", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("\\s+(?:to|at|on|and|in|by|from)$", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("\\s+([,.!?])"), "$1")
            }
            return t.trim().trim(',', ';', ':', '-').trim()
        }
    }
}
