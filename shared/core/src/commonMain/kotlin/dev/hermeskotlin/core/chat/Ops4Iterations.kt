package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * The running turn's steps against the agent's step budget (ported from the iteration-budget-meter plugin's idea,
 * counted on the client): a step is one model call, which is what Hermes' `max_iterations` counts. The gateway's
 * usage frames carry the agent's running `calls` (`tui_gateway/server.py` `_get_usage`, ticked by `session.usage`
 * while a turn runs), so a turn's steps are those minus the ones it started from; the budget is the profile's
 * `agent.max_turns` (unset, 0 or "unlimited": no cap, Hermes' default).
 */
object Ops4Iterations {
    /** The running turn's steps; null while no turn runs or before the gateway said anything. */
    fun running(state: ChatState): Long? {
        if (!state.running) return null
        val now = state.usage ?: return null
        val start = state.turnStartUsage ?: return null
        return (now.calls - start.calls).takeIf { it >= 0 }
    }

    /** What the chat's finished replies took, for the meter's detail. */
    fun stats(messages: List<ChatMessage>, budget: Int?): Ops4StepStats {
        val steps = messages.mapNotNull { (it as? ChatMessage.Assistant)?.usage?.calls?.takeIf { calls -> calls > 0 } }
        return Ops4StepStats(
            turns = steps.size,
            last = steps.lastOrNull(),
            average = if (steps.isEmpty()) null else steps.sum().toDouble() / steps.size,
            most = steps.maxOrNull(),
            atCeiling = if (budget == null) 0 else steps.count { it >= budget },
        )
    }

    /** How full the budget is, 0..1; null without a cap. */
    fun fraction(steps: Long, budget: Int?): Float? = budget?.takeIf { it > 0 }?.let { (steps.toFloat() / it).coerceIn(0f, 1f) }

    /** `agent.max_turns` (or the legacy root `max_turns`) as Hermes resolves it (`resolve_turn_limit`): null is no cap. */
    fun budgetOf(config: JsonObject): Int? {
        val raw = (config["agent"] as? JsonObject)?.get("max_turns") ?: config["max_turns"] ?: return null
        val value = raw as? JsonPrimitive ?: return null
        if (value.booleanOrNull != null && !value.isString) return null
        val number = if (value.isString) {
            val text = value.contentOrNull?.trim()?.lowercase().orEmpty()
            if (text.isEmpty() || text in UNLIMITED) return null
            text.toLongOrNull() ?: text.toDoubleOrNull()?.toLong() ?: return null
        } else {
            value.doubleOrNull?.toLong() ?: return null
        }
        return number.takeIf { it > 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
    }

    private val UNLIMITED = setOf("none", "null", "unlimited", "infinite", "infinity", "inf", "∞", "-1", "0")
}

data class Ops4StepStats(val turns: Int, val last: Long?, val average: Double?, val most: Long?, val atCeiling: Int)

/**
 * The step budget of each gateway and profile, read once from its config (`GET /api/config`) the first time a meter
 * shows and kept for the app's run; a failed read is tried again next time.
 */
class Ops4TurnBudgets(private val config: ConfigApi) {
    private val lock = Mutex()
    private val known = mutableMapOf<Pair<String, String?>, Int?>()

    /** The budget, or null for no cap; [Unknown] when the config couldn't be read. */
    suspend fun of(gateway: GatewayUrl, profile: String?): Ops4Budget {
        val key = gateway.value to profile
        lock.withLock { if (key in known) return Ops4Budget(known[key]) }
        val read = config.values(gateway, profile)
        if (read !is ApiResult.Success) return Unknown
        val budget = Ops4Iterations.budgetOf(read.value)
        lock.withLock { known[key] = budget }
        return Ops4Budget(budget)
    }

    companion object {
        val Unknown = Ops4Budget(null, known = false)
    }
}

data class Ops4Budget(val cap: Int?, val known: Boolean = true)
