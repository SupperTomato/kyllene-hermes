package dev.hermeskotlin.core.cron

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** What a job does about runs it missed while the gateway was down or asleep. */
enum class Ops4CatchUp {
    /** The gateway's own rule (`cron.catch_up_missed`). */
    Default,

    /** One catch-up run for everything missed. */
    RunOnce,

    /** Missed runs are skipped. */
    Skip,
}

/**
 * A scheduled job's own time zone, how late a missed run may still start, and what happens to runs missed beyond
 * that (ported from Wing's `ScheduledTaskEdit`: `timezone`, `grace_minutes`, `catch_up`; the gateway's
 * `cron/jobs_time.py` and `cron/missed_runs.py` hold the rules). Blank [timezone] and null [graceMinutes] follow the
 * profile and the scheduler. Create takes them; an edit sends only what changed ([changes]).
 */
data class Ops4CronTiming(
    val timezone: String = "",
    val graceMinutes: Int? = null,
    val catchUp: Ops4CatchUp = Ops4CatchUp.Default,
) {
    val inUse: Boolean get() = timezone.isNotBlank() || graceMinutes != null || catchUp != Ops4CatchUp.Default

    /** Why the gateway would refuse these, or null; the gateway checks the zone's name itself. */
    fun problem(): Ops4CronTimingProblem? = when {
        graceMinutes != null && graceMinutes !in MIN_GRACE..MAX_GRACE -> Ops4CronTimingProblem.GraceOutOfRange
        timezone.isNotBlank() && !looksLikeZone(timezone.trim()) -> Ops4CronTimingProblem.ZoneName
        else -> null
    }

    /** [draft] with these fields, left out when they follow the defaults. */
    fun applyTo(draft: CronJobDraft): CronJobDraft = draft.copy(
        timezone = timezone.trim().ifEmpty { null },
        graceMinutes = graceMinutes,
        catchUp = catchUpValue,
    )

    /** An edit's `updates` for these fields: only those that differ from [original]. A cleared field is sent empty or null. */
    fun changes(original: Ops4CronTiming): Map<String, JsonElement> = buildMap {
        if (timezone.trim() != original.timezone.trim()) put(TIMEZONE, JsonPrimitive(timezone.trim()))
        if (graceMinutes != original.graceMinutes) put(GRACE, graceMinutes?.let(::JsonPrimitive) ?: JsonNull)
        if (catchUp != original.catchUp) put(CATCH_UP, catchUpValue?.let(::JsonPrimitive) ?: JsonNull)
    }

    private val catchUpValue: Boolean?
        get() = when (catchUp) {
            Ops4CatchUp.Default -> null
            Ops4CatchUp.RunOnce -> true
            Ops4CatchUp.Skip -> false
        }

    companion object {
        const val TIMEZONE = "timezone"
        const val GRACE = "grace_minutes"
        const val CATCH_UP = "catch_up"
        const val MIN_GRACE = 0
        const val MAX_GRACE = 24 * 60

        /** The fields as [job] has them; an odd stored value reads as the default. */
        fun of(job: CronJob): Ops4CronTiming = Ops4CronTiming(
            timezone = job.timezone?.trim().orEmpty(),
            graceMinutes = (job.graceMinutes as? JsonPrimitive)?.let { p ->
                if (p.isString) p.contentOrNull?.trim()?.toIntOrNull() else p.doubleOrNull?.takeIf { it % 1.0 == 0.0 }?.toInt()
            },
            catchUp = when ((job.catchUp as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull) {
                true -> Ops4CatchUp.RunOnce
                false -> Ops4CatchUp.Skip
                null -> Ops4CatchUp.Default
            },
        )

        /** Minutes typed into the form: blank is the default, anything else must be a whole number. */
        fun parseGrace(text: String): Result<Int?> {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return Result.success(null)
            return trimmed.toIntOrNull()?.let { Result.success(it) } ?: Result.failure(IllegalArgumentException(trimmed))
        }

        /** `UTC`, `Europe/Berlin`, `America/Argentina/Buenos_Aires`, `Etc/GMT+3`: the IANA shape, not its list. */
        fun looksLikeZone(name: String): Boolean =
            name.length in 1..64 && name.none { it.isWhitespace() } &&
                name.split('/').all { part -> part.isNotEmpty() && part.all { it.isLetterOrDigit() || it in "_+-" } }
    }
}

enum class Ops4CronTimingProblem { GraceOutOfRange, ZoneName }

/** The device's own IANA time zone, for the form's one-tap fill. */
expect fun ops4DeviceTimeZone(): String
