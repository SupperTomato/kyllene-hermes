package dev.hermeskotlin.core.cron

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlin.time.Clock
import kotlin.time.Instant

/** A scheduled job's run that ended since the last check: what the notification says, and the run's chat to open. */
data class CronAlarmNotice(
    val gatewayUrl: String,
    val jobKey: String,
    val name: String,
    val profile: String?,
    val failed: Boolean,
    val runSessionId: String?,
    val text: String,
)

/** A check's outcome: the runs to tell about, and when to check next (epoch millis; null: nothing is scheduled). */
data class CronAlarmCheck(val notices: List<CronAlarmNotice>, val nextAt: Long?)

/**
 * When to look at the scheduled jobs again and which runs ended, for the phone's local alarms: scheduled-job results
 * without Notifications anywhere or a socket kept open. Times are the gateway's ISO-8601 stamps.
 */
object CronAlarmPlan {
    /** How long after a job's next run the check comes: time for a short run to finish. */
    const val AFTER_RUN_MILLIS = 2 * 60_000L

    /** A job still running (or one whose next run has passed without a new stamp) is looked at again this often. */
    const val RECHECK_MILLIS = 5 * 60_000L

    /** Never sooner than this from now, so a stamp in the past can't loop. */
    const val MIN_WAIT_MILLIS = 60_000L

    /** The key a job's last-seen run is kept under: a job id is only unique in its profile. */
    fun jobKey(job: CronJob): String = "${job.profile.orEmpty()}/${job.id}"

    fun millisOf(stamp: String?): Long? = stamp?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }

    /**
     * The next check: shortly after the soonest next run of an enabled job, or [RECHECK_MILLIS] from [now] while a run
     * is going or one is overdue; null when no job is scheduled.
     */
    fun nextCheckAt(jobs: List<CronJob>, now: Long): Long? {
        val live = jobs.filter { it.enabled && it.state != "paused" && it.state != "completed" }
        val running = live.any { it.lastStatus == RUNNING }
        val soonest = live.mapNotNull { millisOf(it.nextRunAt) }.minOrNull()?.plus(AFTER_RUN_MILLIS)
        val overdue = soonest != null && soonest < now
        val next = listOfNotNull(soonest?.takeIf { !overdue }, (now + RECHECK_MILLIS).takeIf { running || overdue }).minOrNull()
        return next?.coerceAtLeast(now + MIN_WAIT_MILLIS)
    }

    /** The jobs whose last run ended since [seen] (job key to its `last_run_at`); a job not seen before is only noted. */
    fun ended(jobs: List<CronJob>, seen: Map<String, String>): List<CronJob> = jobs.filter { job ->
        val last = job.lastRunAt ?: return@filter false
        val before = seen[jobKey(job)] ?: return@filter false
        last != before && job.lastStatus != RUNNING && job.lastStatus != null && job.lastStatus !in QUIET
    }

    /** A run that ended badly: the notification says it failed. */
    fun failed(job: CronJob): Boolean = job.lastStatus in FAILED

    /** What [jobs] leave seen: each job's latest `last_run_at`, a running one's as it was before. */
    fun seenAfter(jobs: List<CronJob>, seen: Map<String, String>): Map<String, String> = jobs.mapNotNull { job ->
        val key = jobKey(job)
        val last = if (job.lastStatus == RUNNING) seen[key] else job.lastRunAt ?: seen[key]
        last?.let { key to it }
    }.toMap()

    private const val RUNNING = "running"

    /** Ends nobody needs telling about: stopped by the user, or held back by the job's own rules. */
    private val QUIET = setOf("cancelled", "suppressed", "transferred", "queued")
    private val FAILED = setOf("error", "failed", "blocked_config")
}

/**
 * Checks the gateway in use for scheduled-job runs that ended, for the phone's local alarms: reads `GET /api/cron/jobs`,
 * reports the runs that ended since the last check (with the start of the run's last reply), remembers what it saw
 * (per gateway, in [store]) and says when to check next. The first check of a gateway only notes where things stand.
 */
class CronAlarmWatcher(
    private val cron: CronApi,
    private val sessions: SessionsApi,
    private val gateways: GatewayRepository,
    private val auth: AuthApi,
    private val store: KeyValueStore,
    private val clock: Clock = Clock.System,
) {
    private val mutex = Mutex()

    suspend fun check(): CronAlarmCheck = mutex.withLock {
        val gateway = gateways.current() ?: return@withLock CronAlarmCheck(emptyList(), null)
        val url = gateway.gatewayUrl
        val now = clock.now().toEpochMilliseconds()
        if (!auth.hasStoredSession(url)) return@withLock CronAlarmCheck(emptyList(), null)
        val jobs = when (val read = cron.jobs(url)) {
            is ApiResult.Success -> read.value
            // Signed out there: nothing to look at until the app signs in again and syncs.
            ApiResult.SessionExpired, ApiResult.InvalidCredentials -> return@withLock CronAlarmCheck(emptyList(), null)
            // Unreachable for now: try again later.
            else -> return@withLock CronAlarmCheck(emptyList(), now + CronAlarmPlan.RECHECK_MILLIS)
        }
        val all = load()
        val seen = all[gateway.url]
        val ended = if (seen == null) emptyList() else CronAlarmPlan.ended(jobs, seen)
        save(all + (gateway.url to CronAlarmPlan.seenAfter(jobs, seen.orEmpty())))
        val notices = ended.map { job -> notice(gateway.url, url, job) }
        CronAlarmCheck(notices, CronAlarmPlan.nextCheckAt(jobs, now))
    }

    private suspend fun notice(gatewayUrl: String, url: dev.hermeskotlin.core.gateway.GatewayUrl, job: CronJob): CronAlarmNotice {
        val run = (cron.runs(url, job.id, limit = 1, profile = job.profile) as? ApiResult.Success)?.value?.firstOrNull()
        val reply = run?.let { r ->
            (sessions.messages(url, r.id, limit = 4, profile = job.profile) as? ApiResult.Success)?.value?.messages
                ?.lastOrNull { it.role == "assistant" && it.text.isNotBlank() }?.text
        }
        val failed = CronAlarmPlan.failed(job)
        return CronAlarmNotice(
            gatewayUrl = gatewayUrl,
            jobKey = CronAlarmPlan.jobKey(job),
            name = job.name.ifBlank { job.id },
            profile = job.profile,
            failed = failed,
            runSessionId = run?.id,
            text = reply ?: job.lastError.orEmpty(),
        )
    }

    /** Forgets what was seen, so a check after the alarms are turned on again only notes where things stand. */
    suspend fun reset() = mutex.withLock { store.remove(KEY) }

    private suspend fun load(): Map<String, Map<String, String>> =
        store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() } ?: emptyMap()

    private suspend fun save(seen: Map<String, Map<String, String>>) = store.put(KEY, HermesJson.encodeToString(SERIALIZER, seen))

    private companion object {
        const val KEY = "cron_alarms.seen.v1"
        val SERIALIZER = MapSerializer(String.serializer(), MapSerializer(String.serializer(), String.serializer()))
    }
}
