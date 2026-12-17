package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock

/**
 * What the chat's gateway-events cards do (GatewayEvents3.kt): acknowledge prompts a restart lost, let a held queue go,
 * pick a stopped turn back up, pause new subagents, answer the agent's terminal read and ask again once a usage limit
 * lifts. Each goes out only from a tap (asking again: a tap, or the setting that says so), and says why it couldn't.
 */

/** Minute after the limit lifts before asking again, as Murmur waits: the provider's clock and ours differ a little. */
const val GEV_ASK_AGAIN_MARGIN_MS = 60_000L

/** `delegation.status`: the subagents running gateway-wide, whether new ones are held back, and the limits. */
data class GevDelegationStatus(
    val paused: Boolean,
    val maxSpawnDepth: Int?,
    val maxConcurrentChildren: Int?,
    val active: List<GevActiveSubagent>,
) {
    companion object {
        fun parse(result: JsonObject?): GevDelegationStatus? {
            if (result == null || "paused" !in result) return null
            return GevDelegationStatus(
                paused = result.boolean("paused") == true,
                maxSpawnDepth = result.int("max_spawn_depth"),
                maxConcurrentChildren = result.int("max_concurrent_children"),
                active = (result["active"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { row ->
                    val id = row.string("subagent_id") ?: return@mapNotNull null
                    GevActiveSubagent(id, row.string("goal"), row.string("model"), row.string("status"), row.int("depth"), row.int("tool_count"))
                },
            )
        }
    }
}

data class GevActiveSubagent(val id: String, val goal: String?, val model: String?, val status: String?, val depth: Int?, val toolCount: Int?)

/** Why a gateway-events request didn't go, in a line; [unsupported] when this gateway doesn't have the method. */
private fun gevFailure(e: Exception, unsupported: String): String =
    if (e is RpcException && (e.code == -32601 || e.reason == "unsupported_control")) unsupported
    else e.message?.takeIf { it.isNotBlank() } ?: "The gateway didn't answer."

/**
 * Acknowledges the prompts a gateway restart lost (`prompt.resolve_unknown`, which never runs them again), so the ones
 * queued behind them go on. Null when done; else why not.
 */
suspend fun ChatSession.gevDiscardLostTurns(): String? {
    val lost = state.value.gev.lostTurns
    for (turn in lost) {
        try {
            gevCall("prompt.resolve_unknown") {
                put("admission_id", turn.admissionId)
                put("execution_generation", turn.executionGeneration)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return gevFailure(e, "This gateway can't settle a lost reply. Update Hermes, or restart the chat.")
        }
        gevUpdate { it.copy(gev = it.gev.copy(lostTurns = it.gev.lostTurns.filterNot { t -> t.admissionId == turn.admissionId })) }
    }
    gevUpdate { it.copy(gev = it.gev.copy(interrupted = it.gev.interrupted?.takeUnless { c -> c.restart })) }
    return null
}

/** Lets the prompts a Stop held go now (`prompt.resume_queue`). Null when done; else why not. */
suspend fun ChatSession.gevResumeQueue(): String? = try {
    gevCall("prompt.resume_queue")
    gevUpdate { it.copy(gev = it.gev.copy(queueHeld = false, heldCount = 0)) }
    null
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    gevFailure(e, "This gateway can't release held messages. Send a new message to let them go.")
}

/** Picks a stopped turn back up: settles lost prompts first, then sends [GEV_CONTINUE_PROMPT]. */
suspend fun ChatSession.gevContinue(): SendOutcome {
    if (state.value.gev.lostTurns.isNotEmpty()) gevDiscardLostTurns()?.let { why ->
        gevUpdate { it.copy(error = why) }
        return SendOutcome.NotSent
    }
    gevUpdate { it.copy(gev = it.gev.copy(interrupted = null)) }
    return submit(GEV_CONTINUE_PROMPT)
}

fun ChatSession.gevDismissInterrupted() = gevUpdate { it.copy(gev = it.gev.copy(interrupted = null)) }

fun ChatSession.gevDismissProcess(processId: String) =
    gevUpdate { it.copy(gev = it.gev.copy(processes = it.gev.processes.filterNot { p -> p.processId == processId })) }

fun ChatSession.gevDismissReclaim() = gevUpdate { it.copy(gev = it.gev.copy(reclaim = null)) }

fun ChatSession.gevDismissResumeProgress() = gevUpdate { it.copy(gev = it.gev.copy(resumeProgress = null)) }

/** `delegation.status`, or null when the gateway can't say (older, or not connected). */
suspend fun ChatSession.gevDelegationStatus(): GevDelegationStatus? = try {
    GevDelegationStatus.parse(gevGlobalCall("delegation.status") as? JsonObject)
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/**
 * Holds back (or lets through) NEW subagents gateway-wide (`delegation.pause`); the running ones carry on. Returns the
 * state the gateway reports, or throws [IllegalStateException] with why it didn't change.
 */
suspend fun ChatSession.gevSetDelegationPaused(paused: Boolean): Boolean = try {
    val result = gevGlobalCall("delegation.pause") { put("paused", paused) } as? JsonObject
    result.boolean("paused") ?: paused
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    throw IllegalStateException(gevFailure(e, "This gateway can't pause subagents."), e)
}

/**
 * Answers the agent's terminal read [read] with exactly [value] ([gevTerminalReadValue] or `""` for nothing to show).
 * Null when sent; else why not (the card stays).
 */
suspend fun ChatSession.gevAnswerTerminalRead(read: GevTerminalRead, value: String): String? = try {
    gevRespond(read.id, gevTerminalReadAnswer(value))
    gevUpdate { it.copy(gev = it.gev.copy(terminalReads = it.gev.terminalReads.filterNot { r -> r.id == read.id })) }
    null
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    e.message ?: "Couldn't send it."
}

/** The agent gave up waiting on [read] (its 30 s are over): its card goes. */
fun ChatSession.gevExpireTerminalRead(read: GevTerminalRead) =
    gevUpdate { it.copy(gev = it.gev.copy(terminalReads = it.gev.terminalReads.filterNot { r -> r.id == read.id })) }

/**
 * Whether asking [hit]'s question again still fits the chat: nothing runs, the limit hit is still this one and armed, and
 * nothing was asked since (the chat's last prompt is still the one that hit it).
 */
fun ChatState.gevAskAgainFits(hit: GevLimitHit): Boolean {
    val current = gev.limitHit ?: return false
    if (running || !current.armed || current.cancelled || current.resetsAtMillis != hit.resetsAtMillis) return false
    if (current.promptText.isNullOrBlank()) return false
    val last = messages.lastOrNull { it is ChatMessage.User && !it.hidden } as? ChatMessage.User
    return last?.key == current.promptKey
}

/** When asking again goes: a minute after the limit lifts, never in the past. */
fun GevLimitHit.askAgainAtMillis(): Long = resetsAtMillis + GEV_ASK_AGAIN_MARGIN_MS

/**
 * Schedules asking the limit-hit question again once the limit lifts ([GevLimitHit.askAgainAtMillis]), while this chat
 * stays open in the app. It goes only if it still fits ([gevAskAgainFits]); a new prompt meanwhile drops it.
 */
fun ChatSession.gevArmAskAgain(clock: Clock = Clock.System) {
    val hit = state.value.gev.limitHit ?: return
    if (hit.promptText.isNullOrBlank() || hit.armed) return
    gevUpdate { it.copy(gev = it.gev.copy(limitHit = it.gev.limitHit?.copy(armed = true, cancelled = false))) }
    gevAskAgainJob?.cancel()
    gevAskAgainJob = gevLaunch {
        val wait = hit.askAgainAtMillis() - clock.now().toEpochMilliseconds()
        if (wait > 0) delay(wait)
        val now = state.value
        if (!now.gevAskAgainFits(hit)) return@gevLaunch
        val text = now.gev.limitHit?.promptText ?: return@gevLaunch
        gevUpdate { it.copy(gev = it.gev.copy(limitHit = null)) }
        submit(text)
    }
}

/** Calls off asking again; the limit's line stays until dismissed. */
fun ChatSession.gevCancelAskAgain() {
    gevAskAgainJob?.cancel()
    gevAskAgainJob = null
    gevUpdate { it.copy(gev = it.gev.copy(limitHit = it.gev.limitHit?.copy(armed = false, cancelled = true))) }
}

fun ChatSession.gevDismissLimit() {
    gevAskAgainJob?.cancel()
    gevAskAgainJob = null
    gevUpdate { it.copy(gev = it.gev.copy(limitHit = null)) }
}
