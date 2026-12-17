package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.ActiveSessions
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The emergency stop's gateway part over the calls the app already makes: the open chat's own Stop (it knows its turn's
 * generation), then `session.interrupt` for every other session `session.active_list` shows running, and the cron
 * routes' pause and resume. Only the gateway in use: the app talks to one at a time.
 */
class EmergencyStopGatewayOps(
    private val connection: GatewayConnection,
    private val active: ActiveSessions,
    private val cron: CronApi,
    private val host: ChatHost? = null,
) : EmergencyStopGateway {

    private val connected: ConnectionState.Connected? get() = connection.state.value as? ConnectionState.Connected

    override fun reachable(): Boolean = connected != null

    override suspend fun interruptRunning(): Pair<Int, List<String>> {
        val socket = connected ?: return 0 to listOf(NOT_CONNECTED)
        var done = 0
        val failed = mutableListOf<String>()
        val open = host?.session?.value
        val openState = open?.state?.value
        val openIds = setOfNotNull(openState?.storedSessionId, openState?.runtimeSessionId)
        if (open != null && openState?.running == true) {
            try {
                open.interrupt()
                done++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += openState.title?.takeIf { it.isNotBlank() } ?: "open chat"
            }
        }
        for ((storedId, row) in active.live.value.rows) {
            if (!row.status.running || storedId in openIds || row.runtimeId in openIds) continue
            try {
                socket.client.request(
                    "session.interrupt",
                    buildJsonObject {
                        put("session_id", row.runtimeId)
                        row.profile?.takeIf { socket.client.sessionAuthority }?.let { put("profile", it) }
                    },
                )
                done++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += row.title.ifBlank { storedId }
            }
        }
        return done to failed
    }

    /**
     * Stops the turn running in the chat known by any of [chatIds] (stored or runtime ids): the Needs-you board's Stop.
     * The open chat stops through its own Stop; another through `session.interrupt`. False when none of them runs.
     */
    suspend fun stopChat(chatIds: Collection<String>): Boolean {
        val socket = connected ?: return false
        val ids = chatIds.filter { it.isNotBlank() }.toSet()
        val open = host?.session?.value
        val openState = open?.state?.value
        try {
            if (open != null && openState != null && (openState.storedSessionId in ids || openState.runtimeSessionId in ids)) {
                if (!openState.running) return false
                open.interrupt()
                return true
            }
            val row = active.live.value.rows.entries.firstOrNull { (stored, row) -> stored in ids || row.runtimeId in ids }?.value ?: return false
            if (!row.status.running) return false
            socket.client.request(
                "session.interrupt",
                buildJsonObject {
                    put("session_id", row.runtimeId)
                    row.profile?.takeIf { socket.client.sessionAuthority }?.let { put("profile", it) }
                },
            )
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return false
        }
    }

    override suspend fun pauseJobs(): Pair<List<EmergencyStopPausedJob>, List<String>> {
        val gateway = connected?.gateway ?: return emptyList<EmergencyStopPausedJob>() to listOf(NOT_CONNECTED)
        val jobs = when (val listed = cron.jobs(gateway)) {
            is ApiResult.Success -> listed.value
            else -> return emptyList<EmergencyStopPausedJob>() to listOf("routines")
        }
        val paused = mutableListOf<EmergencyStopPausedJob>()
        val failed = mutableListOf<String>()
        for (job in jobs) {
            if (!job.enabled || job.state == "paused" || job.state == "completed") continue
            when (cron.pause(gateway, job.id, job.profile)) {
                is ApiResult.Success -> paused += EmergencyStopPausedJob(gateway.value, job.profile, job.id, job.name)
                else -> failed += job.name.ifBlank { job.id }
            }
        }
        return paused to failed
    }

    override suspend fun resumeJobs(jobs: List<EmergencyStopPausedJob>): Pair<Int, List<String>> {
        var done = 0
        val failed = mutableListOf<String>()
        for (job in jobs) {
            val url = GatewayUrl.parseOrNull(job.gateway)
            // A routine on another gateway than the one in use now waits for that gateway.
            if (url == null || connected?.gateway != url) {
                failed += job.name.ifBlank { job.id }
                continue
            }
            when (cron.resume(url, job.id, job.profile)) {
                is ApiResult.Success -> done++
                else -> failed += job.name.ifBlank { job.id }
            }
        }
        return done to failed
    }

    private companion object {
        const val NOT_CONNECTED = "not connected"
    }
}
