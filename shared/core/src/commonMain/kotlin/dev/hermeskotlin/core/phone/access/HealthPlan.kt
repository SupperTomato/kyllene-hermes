package dev.hermeskotlin.core.phone.access

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.time.Instant

/**
 * The rules of the agent's Health reads and logs, as the connector's `mobile_health_summary` and `mobile_health_log`
 * state them, checked on the phone before Health Connect is asked: ranges, buckets, units and sane amounts.
 */
object HealthPlan {
    enum class Interval(val id: String, val maxDays: Long) {
        Hour("hour", 4), Day("day", 92), Week("week", 731), Month("month", 731);

        companion object {
            fun of(id: String?): Interval? = entries.firstOrNull { it.id == id }
        }
    }

    /** Two years: the longest range a summary covers. */
    const val MAX_DAYS = 731L
    private const val DAY_MS = 86_400_000L

    /** The unit each category is given in. */
    val UNITS: Map<String, String> = mapOf(
        "steps" to "count", "walking_running_distance" to "m", "flights_climbed" to "count", "active_energy" to "kcal",
        "resting_energy" to "kcal", "exercise_minutes" to "min", "heart_rate" to "bpm", "resting_heart_rate" to "bpm",
        "heart_rate_variability" to "ms", "vo2_max" to "mL/kg/min", "respiratory_rate" to "breaths/min", "blood_oxygen" to "%",
        "blood_pressure" to "mmHg", "blood_glucose" to "mmol/L", "lean_body_mass" to "kg", "height" to "m", "weight" to "kg",
        "body_fat" to "%", "water" to "mL", "dietary_energy" to "kcal", "protein" to "g", "carbohydrates" to "g", "fat" to "g",
        "sugar" to "g", "fiber" to "g", "sodium" to "mg", "caffeine" to "mg", "mindful_minutes" to "min", "sleep" to "h",
        "workouts" to "count",
    )

    /** Categories given as a total per bucket; the others as average, minimum, maximum and latest. */
    val SUMMED = setOf("steps", "walking_running_distance", "flights_climbed", "active_energy", "resting_energy",
        "exercise_minutes", "water", "dietary_energy", "protein", "carbohydrates", "fat", "sugar", "fiber", "sodium", "caffeine",
        "mindful_minutes")

    /** What one logged entry may be, in the category's unit: anything outside is a mistake, never logged. */
    val WRITE_LIMITS: Map<String, ClosedFloatingPointRange<Double>> = mapOf(
        "water" to 1.0..5_000.0, "caffeine" to 1.0..1_000.0, "dietary_energy" to 1.0..10_000.0, "protein" to 0.1..1_000.0,
        "carbohydrates" to 0.1..1_000.0, "fat" to 0.1..1_000.0, "sugar" to 0.1..1_000.0, "fiber" to 0.1..500.0,
        "sodium" to 1.0..20_000.0, "weight" to 1.0..500.0, "body_fat" to 1.0..80.0, "mindful_minutes" to 1.0..600.0,
    )

    /** A range to read: from [startMs] up to, not including, [endMs], in [interval] buckets. */
    data class Range(val startMs: Long, val endMs: Long, val interval: Interval)

    /** The range [arguments] ask for, or the reason it can't be read, said as the agent is told. */
    fun range(arguments: JsonObject, nowMs: Long): Result<Range> = runCatching {
        val start = instant(arguments, "start") ?: error("start is an ISO 8601 date and time with timezone")
        val end = instant(arguments, "end") ?: error("end is an ISO 8601 date and time with timezone")
        if (end <= start) error("end must be after start")
        if (start > nowMs) error("start is in the future")
        val days = (end - start + DAY_MS - 1) / DAY_MS
        if (days > MAX_DAYS) error("A summary covers at most two years")
        val asked = (arguments["interval"] as? JsonPrimitive)?.contentOrNull
        val interval = if (asked == null) {
            if (days <= Interval.Day.maxDays) Interval.Day else Interval.Week
        } else {
            Interval.of(asked) ?: error("Health interval must be hour, day, week or month")
        }
        if (days > interval.maxDays) error("${interval.id} buckets cover at most ${interval.maxDays} days")
        Range(start, end, interval)
    }

    /** One entry to log: [value] of [metric] in its unit. */
    data class LogEntry(val metric: String, val value: Double)

    /** The entries of a `health.log`, checked, or why they can't be logged. */
    fun entries(arguments: JsonObject): Result<List<LogEntry>> = runCatching {
        val list = arguments["entries"] as? JsonArray ?: error("entries is a list of 1 to 20 entries")
        if (list.size !in 1..20) error("A Health log needs 1 to 20 entries")
        list.map { item ->
            val entry = item as? JsonObject ?: error("Each entry has a metric and a value")
            val metric = (entry["metric"] as? JsonPrimitive)?.contentOrNull ?: error("Each entry has a metric")
            val raw = entry["value"] as? JsonPrimitive
            val value = raw?.takeIf { !it.isString && it.booleanOrNull == null }?.doubleOrNull ?: error("Each entry has a numeric value")
            val limits = WRITE_LIMITS[metric] ?: error("$metric can't be logged")
            if (value !in limits) error("$value ${UNITS[metric]} of $metric is outside ${limits.start}–${limits.endInclusive}")
            LogEntry(metric, value)
        }
    }

    /** When a log happened: `date` when given (at most a year ago, not in the future), else now. */
    fun logTime(arguments: JsonObject, nowMs: Long): Result<Long> = runCatching {
        if (arguments["date"] == null) return@runCatching nowMs
        val at = instant(arguments, "date") ?: error("date is an ISO 8601 date and time with timezone")
        if (at > nowMs + 60_000) error("date is in the future")
        if (at < nowMs - 366 * DAY_MS) error("date is at most a year ago")
        at
    }

    private fun instant(arguments: JsonObject, name: String): Long? {
        val text = (arguments[name] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        // A time without its zone would be read on the wrong clock.
        if (!ZONED.containsMatchIn(text)) return null
        return runCatching { Instant.parse(text).toEpochMilliseconds() }.getOrNull()
    }

    private val ZONED = Regex("""T\d{2}:\d{2}(:\d{2}(\.\d+)?)?(Z|[+-]\d{2}:?\d{2})$""")

    /** `2026-12-17` for [epochDay] (days since 1970-01-01), the proleptic Gregorian calendar. */
    fun isoDate(epochDay: Long): String {
        val z = epochDay + 719_468
        val era = (if (z >= 0) z else z - 146_096) / 146_097
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
    }
}
