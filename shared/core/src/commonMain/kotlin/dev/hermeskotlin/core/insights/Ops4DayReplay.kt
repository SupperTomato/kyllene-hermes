package dev.hermeskotlin.core.insights

import dev.hermeskotlin.core.admin.KanbanFleetApi
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.cron.problem
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import dev.hermeskotlin.core.sessions.CRON_SOURCE
import dev.hermeskotlin.core.sessions.SessionPage
import dev.hermeskotlin.core.sessions.SessionSummary
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** One hour of the last day: chats that were active in it, chats that started, scheduled runs and failed ones. */
data class Ops4ReplayHour(
    val startEpochSeconds: Double,
    val active: Int,
    val started: Int,
    val cronRuns: Int,
    val failures: Int,
)

/** What happened in one hour, for the scrubber's list: chats (by title) and scheduled runs. */
data class Ops4ReplayItem(val atEpochSeconds: Double, val title: String, val kind: Ops4ReplayKind, val sessionId: String? = null)

enum class Ops4ReplayKind { ChatStarted, ChatActive, CronRun, Failure }

/** The day's digest: chats, tokens today, scheduled runs and failures, and the Kanban board as it stands. */
data class Ops4DayDigest(
    val chats: Int,
    val chatsStarted: Int,
    val tokensToday: Long?,
    val costToday: Double?,
    val cronRuns: Int,
    val failures: Int,
    val kanbanDone: Int?,
    val kanbanRunning: Int?,
    val busiestHour: Double?,
)

data class Ops4DayReplay(val endEpochSeconds: Double, val hours: List<Ops4ReplayHour>, val items: List<Ops4ReplayItem>, val digest: Ops4DayDigest) {
    /** What [hour] (0 = 24 hours ago, 23 = this last hour) holds, newest first. */
    fun itemsIn(hour: Int): List<Ops4ReplayItem> {
        val start = hours.getOrNull(hour)?.startEpochSeconds ?: return emptyList()
        return items.filter { it.atEpochSeconds >= start && it.atEpochSeconds < start + 3_600 }.sortedByDescending { it.atEpochSeconds }
    }
}

/**
 * The last 24 hours, put together on the device from what the gateway already serves (ported from the idea of
 * hermes-office-3D's "Replay 24h & Shift Digest", which reads state.db through its own bridge): the chats and
 * scheduled runs active in the window (`GET /api/sessions`, cron runs are sessions with `source = cron`), the jobs'
 * last failures (`/api/cron/jobs`), today's tokens (`/api/analytics/usage?days=1`) and the Kanban board's counts
 * (`/api/plugins/kanban/stats`, read through [KanbanFleetApi] as it is). Hourly, not per minute: the gateway has
 * no per-minute history without a plugin. Read once when the page opens, or on Refresh.
 */
object Ops4DayReplayBuilder {
    const val HOURS = 24
    private const val HOUR = 3_600.0

    fun build(
        now: Double,
        sessions: List<SessionSummary>,
        jobs: List<CronJob>,
        usage: UsageReport?,
        kanban: Map<String, Int>?,
    ): Ops4DayReplay {
        val start = now - HOURS * HOUR
        val inWindow = sessions.filter { (it.activityAt ?: 0.0) >= start }.distinctBy { it.id }
        val chats = inWindow.filter { it.source != CRON_SOURCE }
        val runs = inWindow.filter { it.source == CRON_SOURCE }
        val failed = jobs.filter { job -> job.problem != null && (job.lastRunEpochSeconds ?: job.missedFireEpochSeconds ?: 0.0) >= start }
        val items = buildList {
            for (chat in chats) {
                val started = chat.startedAt
                if (started != null && started >= start) add(Ops4ReplayItem(started, chat.displayTitle, Ops4ReplayKind.ChatStarted, chat.id))
                val active = chat.lastActive
                if (active != null && active >= start && (started == null || active - started >= 60)) add(Ops4ReplayItem(active, chat.displayTitle, Ops4ReplayKind.ChatActive, chat.id))
            }
            for (run in runs) add(Ops4ReplayItem(run.startedAt ?: run.activityAt ?: now, run.displayTitle, Ops4ReplayKind.CronRun, run.id))
            for (job in failed) add(Ops4ReplayItem(job.lastRunEpochSeconds ?: job.missedFireEpochSeconds ?: now, job.displayName, Ops4ReplayKind.Failure))
        }
        val hours = (0 until HOURS).map { i ->
            val from = start + i * HOUR
            val to = from + HOUR
            Ops4ReplayHour(
                startEpochSeconds = from,
                active = chats.count { overlaps(it, from, to) },
                started = chats.count { (it.startedAt ?: -1.0) in from..<to },
                cronRuns = runs.count { (it.startedAt ?: it.activityAt ?: -1.0) in from..<to },
                failures = failed.count { (it.lastRunEpochSeconds ?: it.missedFireEpochSeconds ?: -1.0) in from..<to },
            )
        }
        val today = usage?.daily?.lastOrNull()
        val busiest = hours.filter { it.active + it.cronRuns > 0 }.maxByOrNull { it.active + it.cronRuns }?.startEpochSeconds
        val digest = Ops4DayDigest(
            chats = chats.size,
            chatsStarted = chats.count { (it.startedAt ?: -1.0) >= start },
            tokensToday = today?.tokens,
            costToday = today?.cost,
            cronRuns = runs.size,
            failures = failed.size,
            kanbanDone = kanban?.let { (it["done"] ?: 0) + (it["archived"] ?: 0) },
            kanbanRunning = kanban?.get("running"),
            busiestHour = busiest,
        )
        return Ops4DayReplay(now, hours, items, digest)
    }

    /** A chat active at some point of [from, to): it started before the hour ended and was last active after it began. */
    private fun overlaps(session: SessionSummary, from: Double, to: Double): Boolean {
        val begin = session.startedAt ?: session.lastActive ?: return false
        val end = session.lastActive ?: begin
        return begin < to && end >= from
    }
}

/** Reads what [Ops4DayReplayBuilder] needs, all at once; a part that fails is left out rather than failing the page. */
class Ops4DayReplayApi(
    private val client: HttpClient,
    private val cron: CronApi,
    private val insights: InsightsApi,
    private val kanban: KanbanFleetApi,
) {
    suspend fun load(url: GatewayUrl, profile: String?, now: Double): ApiResult<Ops4DayReplay> = coroutineScope {
        val jobs = async { cron.jobs(url) }
        val usage = async { insights.usage(url, 1, profile) }
        val board = async { kanban.stats(url, profile, null) }
        val sessions = recentSessions(url, profile, since = now - Ops4DayReplayBuilder.HOURS * 3_600.0)
        if (sessions !is ApiResult.Success) return@coroutineScope sessions.map { error("unreachable") }
        ApiResult.Success(
            Ops4DayReplayBuilder.build(
                now,
                sessions.value,
                (jobs.await() as? ApiResult.Success)?.value.orEmpty(),
                (usage.await() as? ApiResult.Success)?.value,
                (board.await() as? ApiResult.Success)?.value?.byStatus,
            ),
        )
    }

    /** Every source's sessions, newest activity first, until one is older than [since] (at most [MAX_PAGES] pages). */
    private suspend fun recentSessions(url: GatewayUrl, profile: String?, since: Double): ApiResult<List<SessionSummary>> {
        val all = mutableListOf<SessionSummary>()
        for (page in 0 until MAX_PAGES) {
            val read = apiCall {
                client.get(url.resolve("api/sessions")) {
                    profile?.let { parameter("profile", it) }
                    parameter("limit", PAGE)
                    parameter("offset", page * PAGE)
                    parameter("archived", "include")
                    parameter("order", "recent")
                }
            }.map { it.body<SessionPage>() }
            if (read !is ApiResult.Success) return if (all.isEmpty()) read.map { emptyList<SessionSummary>() } else ApiResult.Success(all)
            all += read.value.sessions
            val oldest = read.value.sessions.mapNotNull { it.activityAt }.minOrNull()
            if (read.value.sessions.size < PAGE || oldest == null || oldest < since) break
        }
        return ApiResult.Success(all)
    }

    private companion object {
        const val PAGE = 100
        const val MAX_PAGES = 3
    }
}
