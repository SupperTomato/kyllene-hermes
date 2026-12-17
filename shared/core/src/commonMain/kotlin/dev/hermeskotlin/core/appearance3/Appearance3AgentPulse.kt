package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.chat.string
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.rpc.GatewayEvent
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.JsonObject

/** What an action the agent just took looks like on the wallpaper and the floating pet. */
enum class Appearance3PulseKind { Started, Tool, Asking, Finished, Failed }

/**
 * The agent's activity as this app sees it on its open connection: whether it is [connected], which turns are
 * [running], and the last action ([last], one of [count] so far) for a ripple or a pose.
 */
data class Appearance3Pulse(
    val connected: Boolean = false,
    val running: Set<String> = emptySet(),
    val last: Appearance3PulseKind? = null,
    val lastAt: Long = 0,
    val count: Long = 0,
) {
    val busy: Boolean get() = running.isNotEmpty()
}

/** [pulse] after [event] arrived at [now]; the same pulse for an event that isn't an action. */
fun appearance3PulseAfter(pulse: Appearance3Pulse, event: GatewayEvent, now: Long): Appearance3Pulse {
    val session = event.sessionId ?: ""
    fun action(kind: Appearance3PulseKind, running: Set<String> = pulse.running) =
        pulse.copy(running = running, last = kind, lastAt = now, count = pulse.count + 1)
    return when (event.type) {
        "message.start" -> action(Appearance3PulseKind.Started, pulse.running + session)
        "tool.start", "subagent.start" -> action(Appearance3PulseKind.Tool)
        "approval.request", "clarify.request" -> action(Appearance3PulseKind.Asking)
        "message.complete" -> {
            val status = (event.payload as? JsonObject).string("status")
            val failed = status == "error" || status == "failed"
            action(if (failed) Appearance3PulseKind.Failed else Appearance3PulseKind.Finished, pulse.running - session)
        }
        "error" -> action(Appearance3PulseKind.Failed, pulse.running - session)
        else -> pulse
    }
}

/**
 * The live wallpaper's and the floating pet's view of the agent: read from the events the app's open connection
 * already receives. It asks the gateway nothing, so with no connection (signed out, gateway away, app not running) it
 * says so and stays still. Collected only while something shows it.
 */
class Appearance3AgentPulse(
    private val connection: GatewayConnection,
    scope: CoroutineScope,
    private val clock: () -> Long = { getTimeMillis() },
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val pulses: Flow<Appearance3Pulse> = connection.state.flatMapLatest { state ->
        val connected = state as? ConnectionState.Connected ?: return@flatMapLatest flowOf(Appearance3Pulse())
        connected.client.events
            .runningFold(Appearance3Pulse(connected = true)) { pulse, event -> appearance3PulseAfter(pulse, event, clock()) }
    }

    /** The current pulse; the sharing stops a few seconds after the last viewer goes. */
    val pulse: StateFlow<Appearance3Pulse> = pulses.stateIn(scope, SharingStarted.WhileSubscribed(STOP_AFTER_MS), Appearance3Pulse())

    private companion object {
        const val STOP_AFTER_MS = 5_000L
    }
}
