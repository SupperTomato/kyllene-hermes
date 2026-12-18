package dev.hermeskotlin.core.agents4

import dev.hermeskotlin.core.approvals3.EmergencyStopGatewayOps
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.isRoutineOf
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.ActiveSessions

/**
 * A bot pause's gateway part over calls the app already makes: the running turns `session.active_list` shows for the
 * bot's profile (or its chats' ids), stopped through the Needs-you board's Stop ([EmergencyStopGatewayOps.stopChat]:
 * the open chat's own Stop, else `session.interrupt`), and the bot's routines through the cron routes' pause and resume.
 */
class BotPauseGatewayOps(
    private val connection: GatewayConnection,
    private val active: ActiveSessions,
    private val cron: CronApi,
    private val stopper: EmergencyStopGatewayOps,
) : BotPauseGateway {

    private val connected: ConnectionState.Connected? get() = connection.state.value as? ConnectionState.Connected

    override fun gateway(): String? = connected?.gateway?.value

    override suspend fun runningTurns(bot: String, chatIds: Set<String>): List<BotRunningTurn> {
        val ids = chatIds
        return active.live.value.rows.mapNotNull { (stored, row) ->
            if (!row.status.running) return@mapNotNull null
            val mine = stored in ids || row.runtimeId in ids || botOwnsProfile(bot, row.profile)
            if (!mine) return@mapNotNull null
            BotRunningTurn(listOf(stored, row.runtimeId), row.title.ifBlank { stored })
        }
    }

    override suspend fun stop(turn: BotRunningTurn): Boolean = stopper.stopChat(turn.ids)

    override suspend fun enabledRoutines(bot: String): List<BotPausedRoutine>? {
        val url = connected?.gateway ?: return null
        val jobs = (cron.jobs(url) as? ApiResult.Success)?.value ?: return null
        return jobs.filter { it.isRoutineOf(bot) && it.enabled && it.state != "paused" && it.state != "completed" }
            .map { BotPausedRoutine(it.id, it.profile, it.displayName) }
    }

    override suspend fun pausedRoutineIds(bot: String): Set<String>? {
        val url = connected?.gateway ?: return null
        val jobs = (cron.jobs(url) as? ApiResult.Success)?.value ?: return null
        return jobs.filter { it.isRoutineOf(bot) && (it.paused || !it.enabled) }.mapTo(HashSet()) { it.id }
    }

    override suspend fun pauseRoutine(routine: BotPausedRoutine): Boolean {
        val url = connected?.gateway ?: return false
        return cron.pause(url, routine.id, routine.profile) is ApiResult.Success
    }

    override suspend fun resumeRoutine(routine: BotPausedRoutine): Boolean {
        val url = connected?.gateway ?: return false
        return cron.resume(url, routine.id, routine.profile) is ApiResult.Success
    }

    private fun botOwnsProfile(bot: String, profile: String?): Boolean = when {
        profile != null -> profile.equals(bot, ignoreCase = true)
        // A session-authority gateway names every profile but the launch one, which is the default bot's.
        else -> bot.equals(Bot.DEFAULT, ignoreCase = true) && (connected?.client?.sessionAuthority == true)
    }
}
