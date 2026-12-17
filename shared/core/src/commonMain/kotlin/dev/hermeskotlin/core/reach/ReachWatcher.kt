package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the app may do by itself about an outage, each only when the user switched it on. */
enum class ReachNudge { ConnectTailscale, Wake }

/**
 * What to do by itself now that [failure] has gone on for [attempt] tries: ask Tailscale to connect (the gateway is
 * on the tailnet, auto-connect is on, the app is there and its VPN is down), and wake the gateway's PC (automatic
 * wake is on for it). Once each per outage ([done]); nothing for a device with no network at all, or before the
 * second failed try (one miss is often just a blip).
 */
fun reachOutageNudges(
    failure: GatewayFailure,
    attempt: Int,
    tailnet: Boolean,
    autoConnect: Boolean,
    tailscaleInstalled: Boolean,
    vpnUp: Boolean,
    autoWake: Boolean,
    canWake: Boolean,
    done: Set<ReachNudge>,
): Set<ReachNudge> {
    val unreachable = failure is GatewayFailure.Unreachable && failure.kind != GatewayFailure.Unreachable.Kind.Offline ||
        failure == GatewayFailure.NoResponse
    if (!unreachable || attempt < 2) return emptySet()
    val out = mutableSetOf<ReachNudge>()
    if (ReachNudge.ConnectTailscale !in done && tailnet && autoConnect && tailscaleInstalled && !vpnUp) out += ReachNudge.ConnectTailscale
    if (ReachNudge.Wake !in done && autoWake && canWake) out += ReachNudge.Wake
    return out
}

/**
 * Follows the live connection and, during an outage, does what [reachOutageNudges] says the user allowed: asks
 * Tailscale to connect and then retries until the gateway answers, or sends the gateway PC its wake-up. A
 * connection that comes back starts the next outage afresh.
 */
class ReachWatcher(
    private val connection: GatewayConnection,
    private val gateways: GatewayRepository,
    private val store: ReachStore,
    private val settings: SettingsStore,
    private val tailscale: ReachTailscale,
    private val wake: ReachWake,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            val done = mutableSetOf<ReachNudge>()
            connection.state.collect { state ->
                when (state) {
                    is ConnectionState.Connected, ConnectionState.Idle -> done.clear()
                    is ConnectionState.Reconnecting -> runCatching { act(state, done) }
                    else -> Unit
                }
            }
        }
    }

    private suspend fun act(state: ConnectionState.Reconnecting, done: MutableSet<ReachNudge>) {
        val gateway = gateways.current() ?: return
        val reach = store.get(gateway.url)
        val tailnet = reachIsTailnet(gateway.gatewayUrl) || gateway.localGatewayUrl?.let(::reachIsTailnet) == true
        val nudges = reachOutageNudges(
            failure = state.failure,
            attempt = state.attempt,
            tailnet = tailnet,
            autoConnect = settings.settings.value?.tailscaleAutoConnect == true,
            tailscaleInstalled = tailscale.available && tailscale.installed(),
            vpnUp = tailscale.vpnUp(),
            autoWake = reach.autoWake,
            canWake = reach.canWake,
            done = done,
        )
        if (ReachNudge.ConnectTailscale in nudges) {
            done += ReachNudge.ConnectTailscale
            if (tailscale.connect(fromTap = false)) scope.launch { retryUntilConnected(connection) }
        }
        if (ReachNudge.Wake in nudges) {
            done += ReachNudge.Wake
            ReachWakeLog.record(gateway.url, wake.wake(reach))
        }
    }
}

/** Retries every two seconds for [seconds] seconds, or until the connection is up: a VPN or a PC coming up. */
suspend fun retryUntilConnected(connection: GatewayConnection, seconds: Int = 30) {
    repeat(seconds / 2) {
        delay(2_000)
        if (connection.state.value is ConnectionState.Connected) return
        connection.retry()
    }
}

/** When each gateway was last sent a wake-up and how it went, for the "Wake-up sent at …" line. */
object ReachWakeLog {
    data class Entry(val atMillis: Long, val result: ReachWakeResult)

    private val _last = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Entry>>(emptyMap())
    val last: kotlinx.coroutines.flow.StateFlow<Map<String, Entry>> = _last

    fun record(gateway: String, result: ReachWakeResult) {
        _last.value = _last.value + (gateway to Entry(io.ktor.util.date.getTimeMillis(), result))
    }
}
