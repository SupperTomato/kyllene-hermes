package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.cron.CronJobDraft

/*
 * Proactive check-ins: ordinary gateway cron jobs, made only when the user confirms, one per slot (morning, midday,
 * evening) plus an optional "radar" that looks in every so often through the active hours. Each prompt carries the
 * user's preferences (what to tell them about, what never, when, how) between markers, so the job itself is where
 * they live and every device reads them back from it. A check-in answers [SILENT] (the gateway then delivers nothing)
 * unless something needs the user; what it does say goes to the gateway's Inbox, and from there through the app's
 * notification rules under a category of its own.
 */

/** The check-in slots. */
enum class ProactiveSlot(val key: String, val defaultMinute: Int) {
    Morning("morning", 8 * 60),
    Midday("midday", 12 * 60 + 30),
    Evening("evening", 19 * 60),
    Radar("radar", 0),
}

/** How often the radar looks in, in minutes. */
enum class ProactivePace(val minutes: Int) { Calm(240), Steady(120), Brisk(60), Close(30) }

/** What a check-in may do: only prepare and propose, or also act on low-risk things the preferences allow. */
enum class ProactiveAutonomy { Prepare, Act }

/** The user's words for the check-ins, in four parts. */
data class ProactivePreferences(
    val tellMe: String = "",
    val never: String = "",
    val `when`: String = "",
    val how: String = "",
) {
    val blank: Boolean get() = tellMe.isBlank() && never.isBlank() && `when`.isBlank() && how.isBlank()
}

/** The check-ins as the user set them up. Days run 1 (Monday) to 7 (Sunday). */
data class ProactiveCheckInPlan(
    val slots: Map<ProactiveSlot, Int> = emptyMap(),
    val pace: ProactivePace = ProactivePace.Steady,
    val days: Set<Int> = (1..7).toSet(),
    /** Quiet hours as minutes of the day, from and until; equal means none. */
    val quietFrom: Int = 22 * 60,
    val quietUntil: Int = 7 * 60,
    val autonomy: ProactiveAutonomy = ProactiveAutonomy.Prepare,
    val preferences: ProactivePreferences = ProactivePreferences(),
)

object ProactiveCheckIns {
    /** What a check-in job's name starts with: new jobs get this one. */
    const val NAME_PREFIX = "Luna: check-in ("

    /** What the names of check-ins made before the app was called Luna start with: still found and edited. */
    const val LEGACY_NAME_PREFIX = "Kyllene: check-in ("
    const val PREFS_START = "=== Owner's check-in preferences ==="
    const val PREFS_END = "=== End of preferences ==="
    private const val AUTONOMY_PREPARE = "Autonomy: prepare only."
    private const val AUTONOMY_ACT = "Autonomy: may act."

    fun name(slot: ProactiveSlot): String = "$NAME_PREFIX${slot.key})"

    /** The name [slot]'s check-in had before the app was called Luna. */
    fun legacyName(slot: ProactiveSlot): String = "$LEGACY_NAME_PREFIX${slot.key})"

    /** The slot a job is the check-in of, by its name (Luna's or the older one); null for any other job. */
    fun slotOf(job: CronJob): ProactiveSlot? = slotOfName(job.name)

    /** The slot a job named [name] is the check-in of; null for any other name. */
    fun slotOfName(name: String?): ProactiveSlot? = ProactiveSlot.entries.firstOrNull { name == name(it) || name == legacyName(it) }

    /** Whether [title] (a job's name, or a notification's title) is a check-in's, by either name. */
    fun isCheckIn(title: String?): Boolean = title != null && (title.startsWith(NAME_PREFIX) || title.startsWith(LEGACY_NAME_PREFIX))

    /**
     * The check-in jobs among [jobs], by slot. Should a slot have both an older job and one named as Luna names it,
     * Luna's is the one: it is the one this app made last.
     */
    fun find(jobs: List<CronJob>): Map<ProactiveSlot, CronJob> {
        val found = LinkedHashMap<ProactiveSlot, CronJob>()
        for (job in jobs) {
            val slot = slotOf(job) ?: continue
            val had = found[slot]
            if (had == null || (had.name != name(slot) && job.name == name(slot))) found[slot] = job
        }
        return found
    }

    /** The cron day-of-week field for [days] (cron counts Sunday as 0). */
    fun dayField(days: Set<Int>): String {
        val wanted = days.filter { it in 1..7 }.map { it % 7 }.sorted()
        return if (wanted.isEmpty() || wanted.size == 7) "*" else wanted.joinToString(",")
    }

    /** Whether [minute] of the day falls in quiet hours from [from] to [until] (which may run past midnight). */
    fun quiet(minute: Int, from: Int, until: Int): Boolean = when {
        from == until -> false
        from < until -> minute in from until until
        else -> minute >= from || minute < until
    }

    /** The hours of the day outside quiet hours, for the radar. */
    fun activeHours(from: Int, until: Int): List<Int> = (0..23).filter { h -> !quiet(h * 60, from, until) }

    /** A cron expression for [slot] in [plan]; null when it can't run (a time in quiet hours, or no active hours). */
    fun schedule(slot: ProactiveSlot, plan: ProactiveCheckInPlan): String? {
        val dow = dayField(plan.days)
        if (slot != ProactiveSlot.Radar) {
            val minute = plan.slots[slot] ?: slot.defaultMinute
            if (quiet(minute, plan.quietFrom, plan.quietUntil)) return null
            return "${minute % 60} ${minute / 60} * * $dow"
        }
        val hours = activeHours(plan.quietFrom, plan.quietUntil)
        if (hours.isEmpty()) return null
        val hourField = hoursField(hours, (plan.pace.minutes / 60).coerceAtLeast(1))
        return if (plan.pace.minutes < 60) "*/${plan.pace.minutes} $hourField * * $dow" else "0 $hourField * * $dow"
    }

    /** [hours] as a cron hour field, every [step] hours of them. */
    internal fun hoursField(hours: List<Int>, step: Int): String {
        val picked = hours.filterIndexed { i, _ -> i % step == 0 }
        val first = picked.first()
        val last = hours.last()
        // A plain run (8-21) with a step says it shortest; quiet hours that wrap past midnight leave a list.
        val contiguous = hours == (first..last).toList()
        return when {
            contiguous && step == 1 -> if (first == 0 && last == 23) "*" else "$first-$last"
            contiguous -> "$first-$last/$step"
            else -> picked.joinToString(",")
        }
    }

    /** The job's prompt: what a check-in is for, its slot and autonomy, and the preferences between markers. */
    fun prompt(slot: ProactiveSlot, plan: ProactiveCheckInPlan): String = buildString {
        append(
            when (slot) {
                ProactiveSlot.Morning -> "This is the owner's scheduled morning check-in: help them start the day."
                ProactiveSlot.Midday -> "This is the owner's scheduled midday check-in: see how the day is going."
                ProactiveSlot.Evening -> "This is the owner's scheduled evening check-in: wrap up the day and look at tomorrow."
                ProactiveSlot.Radar -> "This is a short scheduled look-in by the owner's assistant, between the check-ins."
            },
        )
        append("\n\nRead the owner's preferences at the end first, and follow them over anything else here.\n\n")
        append(
            """
Review what you know: your memory of the owner, the goals and open loops you track, scheduled jobs coming up or
failed, and, read-only, any calendar, task or mail tools you have. Then decide whether anything needs the owner now.

If nothing needs them, or it would break their preferences, answer with exactly [SILENT] and nothing else.
Otherwise write one short message, at most three sentences, in plain words that read well aloud: what needs them
and why now. Never repeat something you already told them unless it changed.
""".trimIndent(),
        )
        append("\n\n")
        append(
            when (plan.autonomy) {
                ProactiveAutonomy.Prepare -> "$AUTONOMY_PREPARE Do not take actions yourself: prepare what helps and propose it."
                ProactiveAutonomy.Act -> "$AUTONOMY_ACT You may do small, reversible things their preferences allow, and say what you did."
            },
        )
        append("\n\n").append(PREFS_START).append('\n')
        section("Tell me about", plan.preferences.tellMe)
        section("Never tell me about", plan.preferences.never)
        section("When", plan.preferences.`when`)
        section("How", plan.preferences.how)
        append(PREFS_END)
    }

    private fun StringBuilder.section(title: String, text: String) {
        append(title).append(":\n").append(text.trim().ifEmpty { "(nothing said)" }).append("\n\n")
    }

    /** The preferences written into a check-in's [prompt], read back; empty when it holds none. */
    fun preferencesOf(prompt: String): ProactivePreferences {
        val start = prompt.indexOf(PREFS_START)
        val end = prompt.indexOf(PREFS_END)
        if (start < 0 || end < start) return ProactivePreferences()
        val body = prompt.substring(start + PREFS_START.length, end)
        val titles = listOf("Tell me about", "Never tell me about", "When", "How")
        val parts = mutableMapOf<String, String>()
        var current: String? = null
        val buffer = StringBuilder()
        fun flush() {
            current?.let { parts[it] = buffer.toString().trim().takeUnless { t -> t == "(nothing said)" }.orEmpty() }
            buffer.clear()
        }
        for (line in body.lines()) {
            val title = titles.firstOrNull { line.trim() == "$it:" }
            if (title != null) {
                flush()
                current = title
            } else if (current != null) {
                buffer.append(line).append('\n')
            }
        }
        flush()
        return ProactivePreferences(parts["Tell me about"].orEmpty(), parts["Never tell me about"].orEmpty(), parts["When"].orEmpty(), parts["How"].orEmpty())
    }

    /** The autonomy a check-in's [prompt] gives. */
    fun autonomyOf(prompt: String): ProactiveAutonomy = if (AUTONOMY_ACT in prompt) ProactiveAutonomy.Act else ProactiveAutonomy.Prepare

    /** The plan as the gateway's check-in [jobs] hold it, over [base] for what they don't say (days, pace, quiet hours). */
    fun planOf(jobs: Map<ProactiveSlot, CronJob>, base: ProactiveCheckInPlan = ProactiveCheckInPlan()): ProactiveCheckInPlan {
        val first = jobs.values.firstOrNull() ?: return base
        val slots = jobs.filterKeys { it != ProactiveSlot.Radar }.mapValues { (slot, job) -> minuteOf(job.editableSchedule) ?: slot.defaultMinute }
        return base.copy(
            slots = slots + (if (ProactiveSlot.Radar in jobs) mapOf(ProactiveSlot.Radar to 0) else emptyMap()),
            autonomy = autonomyOf(first.prompt),
            preferences = preferencesOf(first.prompt),
            days = daysOf(first.editableSchedule) ?: base.days,
        )
    }

    /** `M H * * D` → the minute of the day; null for any other shape. */
    internal fun minuteOf(cron: String): Int? {
        val f = cron.trim().split(Regex("\\s+"))
        if (f.size != 5) return null
        val m = f[0].toIntOrNull() ?: return null
        val h = f[1].toIntOrNull() ?: return null
        return h * 60 + m
    }

    /** A cron expression's day-of-week field as days 1 (Monday) to 7; null for any other shape. */
    internal fun daysOf(cron: String): Set<Int>? {
        val f = cron.trim().split(Regex("\\s+"))
        if (f.size != 5) return null
        if (f[4] == "*") return (1..7).toSet()
        return f[4].split(',').mapNotNull { it.toIntOrNull() }.map { if (it == 0) 7 else it }.toSet().takeIf { it.isNotEmpty() }
    }

    fun draft(slot: ProactiveSlot, plan: ProactiveCheckInPlan, model: ProactiveModel = ProactiveModel(null, null)): CronJobDraft? {
        val schedule = schedule(slot, plan) ?: return null
        return CronJobDraft(name(slot), prompt(slot, plan), schedule, deliver = "inbox", model = model.model, provider = model.provider)
    }
}

/** What went wrong with a check-in last time, if anything: it couldn't start, failed, or what it said didn't arrive. */
enum class ProactiveCheckInTrouble { Missed, Failed, Undelivered, PausedByGateway }

fun proactiveCheckInTrouble(job: CronJob): ProactiveCheckInTrouble? = when {
    job.missedFire -> ProactiveCheckInTrouble.Missed
    job.paused && !job.pausedReason.isNullOrBlank() -> ProactiveCheckInTrouble.PausedByGateway
    job.lastStatus == "error" || !job.lastError.isNullOrBlank() && job.lastStatus != "ok" -> ProactiveCheckInTrouble.Failed
    job.lastStatus == "delivery_failed" || !job.lastDeliveryError.isNullOrBlank() -> ProactiveCheckInTrouble.Undelivered
    else -> null
}

/**
 * When the next check-in runs, on the gateway's own clock: `HH:MM` and its UTC offset as the gateway wrote them
 * (`2026-12-17T08:00:00-08:00` → `08:00`, `-08:00`); null when none is planned.
 */
fun proactiveGatewayClock(iso: String?): Pair<String, String>? {
    val text = iso?.trim() ?: return null
    val t = text.indexOf('T').takeIf { it > 0 } ?: return null
    val clock = text.substring(t + 1).take(5).takeIf { Regex("\\d\\d:\\d\\d").matches(it) } ?: return null
    val zone = Regex("(Z|[+-]\\d\\d:?\\d\\d)$").find(text)?.value?.let { if (it == "Z") "UTC" else it } ?: ""
    return clock to zone
}

/** The soonest of [jobs]' next runs (ISO strings ordered by their epoch time). */
fun proactiveNextCheckIn(jobs: Collection<CronJob>): CronJob? =
    jobs.filter { !it.paused && it.nextRunEpochSeconds != null }.minByOrNull { it.nextRunEpochSeconds ?: Double.MAX_VALUE }
