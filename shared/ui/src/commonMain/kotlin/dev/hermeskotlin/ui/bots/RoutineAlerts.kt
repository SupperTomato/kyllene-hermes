package dev.hermeskotlin.ui.bots

import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.bots.ROUTINE_DISMISSALS_META_KEY
import dev.hermeskotlin.core.bots.coversRoutineFailure
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.cron.isRoutineOf
import dev.hermeskotlin.core.cron.missedLastFire
import dev.hermeskotlin.core.cron.problem
import dev.hermeskotlin.core.notify3.notify3Overdue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

internal val CronJob.routineDismissalKey: String get() = "${profile ?: Bot.DEFAULT}:$id"

/** Only hide a failure when the gateway identifies which occurrence it belongs to. */
internal val CronJob.routineFailureOccurrence: String?
    @OptIn(ExperimentalTime::class)
    get() {
        val (kind, at) = when {
            paused -> "paused" to pausedAt
            state == "error" -> "stopped" to lastRunAt
            missedLastFire -> "missed" to ((fireError as? JsonObject)?.get("at") as? JsonPrimitive)?.contentOrNull
            // Overdue (Notify3Overdue.kt): each next run the scheduler missed is its own occurrence.
            problem == null && nextRunAt != null -> "overdue" to nextRunAt
            else -> "run" to lastRunAt
        }
        return at?.takeIf { runCatching { Instant.parse(it) }.isSuccess }?.let { "$kind:$it" }
    }

/**
 * Each bot's routine that needs the user: its last run went wrong (even paused, when the scheduler paused it for
 * that), or it's on and more than five minutes past its next run ([notify3Overdue]: the scheduler is stuck).
 */
@OptIn(ExperimentalTime::class)
internal fun failingRoutines(
    bots: List<Bot>,
    jobs: List<CronJob>,
    nowMillis: Long = kotlin.time.Clock.System.now().toEpochMilliseconds(),
): Map<String, CronJob> = bots.mapNotNull { bot ->
    val dismissed = bot.uiMeta?.get(ROUTINE_DISMISSALS_META_KEY) as? JsonObject
    jobs.firstOrNull { job ->
        val failing = job.problem != null && (!job.paused || !job.pausedReason.isNullOrBlank())
        job.isRoutineOf(bot.name) && (failing || job.notify3Overdue(nowMillis)) &&
            job.routineFailureOccurrence?.let { dismissed?.coversRoutineFailure(job.routineDismissalKey, it) } != true
    }?.let { bot.name to it }
}.toMap()
