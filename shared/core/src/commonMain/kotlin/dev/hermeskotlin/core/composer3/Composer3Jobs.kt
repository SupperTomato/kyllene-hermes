package dev.hermeskotlin.core.composer3

import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.cron.CronJobDraft
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import dev.hermeskotlin.core.sessions.SessionsApi

/**
 * The gateway calls composer3 makes: a scheduled job or a watcher created only when the user confirms one (each is an
 * ordinary cron job, listed in Scheduled where it can be paused or deleted), and the watchers' readings, read from
 * their runs. Nothing here runs on its own.
 */
class Composer3Jobs(private val cron: CronApi, private val sessions: SessionsApi) {

    /** Creates the job [intent] describes, in [profile]'s store, its replies kept on the gateway (`local`). */
    suspend fun schedule(url: GatewayUrl, intent: Composer3ScheduleIntent, offsetMinutes: Int, profile: String?): ApiResult<CronJob> =
        create(url, intent.name.ifBlank { intent.prompt.take(60) }, intent.prompt, intent.whenAt.gatewaySchedule(offsetMinutes), profile)

    /** Creates a job from the confirmed card's fields as they stand. */
    suspend fun create(url: GatewayUrl, name: String, prompt: String, schedule: String, profile: String?): ApiResult<CronJob> =
        cron.create(url, CronJobDraft(name = name.trim(), prompt = prompt.trim(), schedule = schedule.trim(), deliver = "local"), profile)

    /** Creates a watcher of [what], checked on [schedule]. */
    suspend fun watch(url: GatewayUrl, what: String, schedule: String, profile: String?): ApiResult<CronJob> =
        create(url, composer3WatcherName(what), composer3WatcherPrompt(what), schedule, profile)

    /** The gateway's watchers, across profiles. */
    suspend fun watchers(url: GatewayUrl): ApiResult<List<CronJob>> = cron.jobs(url).map { jobs -> jobs.filter { it.isComposer3Watcher } }

    /** The last [limit] readings of [job], newest first: each run's last reply, read for its value. */
    suspend fun readings(url: GatewayUrl, job: CronJob, limit: Int = 5): List<Composer3Reading> {
        val runs = (cron.runs(url, job.id, limit, job.profile) as? ApiResult.Success)?.value.orEmpty()
        return runs.take(limit).mapNotNull { run ->
            val page = (sessions.messages(url, run.id, limit = 8, profile = job.profile, inlineImages = false) as? ApiResult.Success)?.value
            val reply = page?.messages?.lastOrNull { it.role == "assistant" && it.text.isNotBlank() }?.text ?: return@mapNotNull null
            val value = composer3WatcherValue(reply) ?: return@mapNotNull null
            Composer3Reading(run.lastActive ?: run.startedAt, value, composer3WatcherChange(reply))
        }
    }

    suspend fun pause(url: GatewayUrl, job: CronJob) = if (job.paused) cron.resume(url, job.id, job.profile) else cron.pause(url, job.id, job.profile)

    suspend fun runNow(url: GatewayUrl, job: CronJob) = cron.trigger(url, job.id, job.profile)

    suspend fun delete(url: GatewayUrl, job: CronJob) = cron.delete(url, job.id, job.profile)
}
