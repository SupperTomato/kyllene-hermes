package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.cron.CronJob

/** A scheduled job is overdue once its next run is this far past without starting: the scheduler is stuck. */
const val NOTIFY3_OVERDUE_MS = 5 * 60_000L

/**
 * Whether [this] job should have run by [nowMillis] and hasn't: it's on (not paused, done or stopped) and its next
 * run is more than [NOTIFY3_OVERDUE_MS] past. A job that's running now isn't overdue: the gateway moves its next run on
 * as it starts, so a next run still in the past means nothing picked it up.
 */
fun CronJob.notify3Overdue(nowMillis: Long): Boolean {
    if (!enabled || state in setOf("paused", "completed", "error")) return false
    val next = nextRunEpochSeconds ?: return false
    return nowMillis - (next * 1000).toLong() > NOTIFY3_OVERDUE_MS
}

/** How long [this] job is overdue at [nowMillis], in whole minutes; 0 when it isn't. */
fun CronJob.notify3OverdueMinutes(nowMillis: Long): Long {
    if (!notify3Overdue(nowMillis)) return 0
    val next = nextRunEpochSeconds ?: return 0
    return (nowMillis - (next * 1000).toLong()) / 60_000L
}
