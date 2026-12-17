package dev.hermeskotlin.core.reach

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * How long the gateway takes to answer this socket, from the heartbeat's `gateway.ping`, which the gateway answers on
 * its read loop at once (tui_gateway/ws.py), and the first `client.capabilities`. A few milliseconds is a direct LAN
 * or Tailscale path; hundreds is a relay or a weak mobile link.
 */
class ReachRoundTrip(private val clock: () -> Long) {

    private val _millis = MutableStateFlow<Long?>(null)

    /** The latest round trip in milliseconds; null until one is measured. */
    val millis: StateFlow<Long?> = _millis.asStateFlow()

    // One ping is out at a time: the heartbeat sends the next only after its interval.
    @kotlin.concurrent.Volatile private var out: Pair<String, Long>? = null

    /** A ping with [id] goes out now. */
    fun sent(id: String) {
        out = id to clock()
    }

    /** A reply with [id] came in: when it's the ping out, that's a round trip. */
    fun answered(id: String) {
        val (pingId, at) = out ?: return
        if (pingId != id) return
        out = null
        sample(clock() - at)
    }

    /** A round trip of [millis] measured some other way (a request and its reply). */
    fun sample(millis: Long) {
        if (millis >= 0) _millis.value = millis
    }
}

/**
 * One `gateway.ping` request on [client], timed: any reply (an error from an older gateway too) is a round trip. Null
 * when none comes within [timeoutMillis].
 */
suspend fun reachTimePing(client: dev.hermeskotlin.core.rpc.JsonRpcClient, timeoutMillis: Long = 3_000): Long? {
    val sent = client.clockMillis()
    val answered = kotlinx.coroutines.withTimeoutOrNull(timeoutMillis) {
        try {
            // Its own timeout is later than ours, so a reply that never came is ours to call.
            client.request("gateway.ping", timeoutMs = timeoutMillis + 1_000)
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: dev.hermeskotlin.core.rpc.RpcException) {
            // Answered, if only to say no.
            true
        } catch (_: Exception) {
            // The link went: no round trip to tell.
            false
        }
    } ?: return null
    return if (answered) client.clockMillis() - sent else null
}

/** How [millis] reads: under a second in milliseconds, else in seconds with one decimal. */
fun reachRoundTripLabel(millis: Long): String =
    if (millis < 1_000) "$millis ms" else "${millis / 1_000}.${(millis % 1_000) / 100} s"

/** Slow enough to name: over this, the link is probably relayed or weak. */
const val REACH_SLOW_ROUND_TRIP_MS = 300L
