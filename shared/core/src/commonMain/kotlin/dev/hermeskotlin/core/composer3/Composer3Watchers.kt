package dev.hermeskotlin.core.composer3

import dev.hermeskotlin.core.cron.CronJob

/**
 * Watchers: ordinary cron jobs named "Watch: …" whose runs report one value, shown as cards with the last value, what
 * changed and its history (bhargavmehta01/petasos's cron-only watchers, behaviour only, written afresh). Named "Watch"
 * so they can't be taken for anything else the Scheduled list holds.
 */
const val COMPOSER3_WATCH_PREFIX = "Watch: "

/** The job name a watcher of [what] gets. */
fun composer3WatcherName(what: String): String = COMPOSER3_WATCH_PREFIX + what.trim().lineSequence().first().take(60)

val CronJob.isComposer3Watcher: Boolean get() = name.startsWith(COMPOSER3_WATCH_PREFIX.trim())

/** What the watcher watches, from its name. */
val CronJob.composer3WatchedThing: String get() = name.removePrefix(COMPOSER3_WATCH_PREFIX.trim()).trim()

/** The prompt each run of a watcher of [what] sends: one line with the value, then what changed. */
fun composer3WatcherPrompt(what: String): String =
    "Watch: ${what.trim()}\n\n" +
        "Check this now. Answer in exactly this form:\n" +
        "VALUE: <the current value or state, in a few words>\n" +
        "CHANGE: <what changed since the last check, or \"No change\">\n" +
        "Keep it short. Don't take any other action."

/** The value a watcher's run reported: its VALUE line, else its first line. */
fun composer3WatcherValue(reply: String): String? {
    val lines = reply.lines().map { it.trim().trim('*', '_', '`').trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return null
    val value = lines.firstOrNull { it.startsWith("VALUE:", ignoreCase = true) }?.substringAfter(':')?.trim()?.trim('*', '_', '`')?.trim()
    return (value ?: lines.first()).take(200)
}

/** What a watcher's run said changed: its CHANGE line, if any. */
fun composer3WatcherChange(reply: String): String? =
    reply.lines().map { it.trim().trim('*', '_', '`').trim() }
        .firstOrNull { it.startsWith("CHANGE:", ignoreCase = true) }?.substringAfter(':')?.trim()?.trim('*', '_', '`')?.trim()?.takeIf { it.isNotEmpty() }?.take(200)

/** A watcher's reading at one run: when it ran (epoch seconds) and what it said. */
data class Composer3Reading(val at: Double?, val value: String, val change: String? = null)

/**
 * Whether the newest of [readings] (newest first) differs from the one before: the run said so, or its value isn't the
 * same. Null with fewer than two readings and no word from the run.
 */
fun composer3Changed(readings: List<Composer3Reading>): Boolean? {
    val latest = readings.firstOrNull() ?: return null
    latest.change?.let { said -> return !said.trim().trimEnd('.').equals("no change", ignoreCase = true) }
    val before = readings.getOrNull(1) ?: return null
    return normalizePhrase(latest.value) != normalizePhrase(before.value)
}
