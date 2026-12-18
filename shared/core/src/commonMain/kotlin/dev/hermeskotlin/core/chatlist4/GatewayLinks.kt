package dev.hermeskotlin.core.chatlist4

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * One signed-in gateway as the cross-gateway features reach it (chatlist4): its RPC calls and events over a socket of
 * its own, or over the app's own socket when it is the gateway in use. [close] lets the socket go.
 */
interface GatewayLink {
    val gateway: SavedGateway

    /** The socket is up, so [call] can go out now. */
    val connected: Flow<Boolean>

    /** The gateway's server events, by type, while the socket is up. */
    val events: Flow<String>

    /** One JSON-RPC call; throws [RpcException] on a refusal and when the socket isn't up within [waitMs]. */
    suspend fun call(method: String, params: JsonObject, timeoutMs: Long, waitMs: Long = LINK_WAIT_MS): JsonElement

    fun close()

    companion object {
        /** How long a call waits for the socket to come up before it gives up. */
        const val LINK_WAIT_MS = 20_000L
    }
}

/** Where cross-gateway links come from: [GatewayLinks] in the app, a fake in tests. */
fun interface GatewayLinkSource {
    fun open(gateway: SavedGateway): GatewayLink
}

/**
 * Sockets to the other signed-in gateways, opened only while something holds one (a relay that's switched on, a
 * cross-gateway room sending a message) and closed with the last [GatewayLink.close]. The gateway in use is reached
 * over the app's own [main] socket, never a second one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GatewayLinks(
    private val main: GatewayConnection,
    /** A fresh connection for another gateway: same engine, sign-in and network rules as the app's own. */
    private val newConnection: () -> GatewayConnection,
) : GatewayLinkSource {
    private val lock = Mutex()
    private val held = mutableMapOf<String, Held>()

    private class Held(val connection: GatewayConnection, var refs: Int)

    override fun open(gateway: SavedGateway): GatewayLink = Link(gateway)

    private inner class Link(override val gateway: SavedGateway) : GatewayLink {
        private var side: GatewayConnection? = null
        private var closed = false

        /** The app's socket while it is on this gateway, else this link's own (opened on first use). */
        private suspend fun connection(): GatewayConnection {
            if (main.isConnectedTo(gateway.gatewayUrl.value)) return main
            side?.let { return it }
            return lock.withLock {
                check(!closed) { "link closed" }
                val entry = held.getOrPut(gateway.url) { Held(newConnection().also { it.start(gateway) }, 0) }
                entry.refs++
                side = entry.connection
                entry.connection
            }
        }

        override val connected: Flow<Boolean> = kotlinx.coroutines.flow.flow {
            emit(connection())
        }.flatMapLatest { it.state }.map { it is ConnectionState.Connected && it.gateway == gateway.gatewayUrl }

        override val events: Flow<String> = kotlinx.coroutines.flow.flow {
            emit(connection())
        }.flatMapLatest { it.state }.flatMapLatest { state ->
            (state as? ConnectionState.Connected)?.takeIf { it.gateway == gateway.gatewayUrl }?.client?.events?.map { it.type } ?: emptyFlow()
        }

        override suspend fun call(method: String, params: JsonObject, timeoutMs: Long, waitMs: Long): JsonElement {
            val connection = connection()
            val up = withTimeoutOrNull(waitMs) {
                connection.state.first { it is ConnectionState.Connected && it.gateway == gateway.gatewayUrl } as ConnectionState.Connected
            } ?: throw RpcException(0, "${gateway.label} isn't reachable right now.")
            return up.client.request(method, params, timeoutMs)
        }

        override fun close() {
            if (closed) return
            closed = true
            val mine = side ?: return
            side = null
            // Not suspending: a close from a finally or a dispose must not wait. The map is only touched under the lock
            // elsewhere; a close racing an open of the same gateway at worst keeps the socket for the other holder.
            val entry = held[gateway.url] ?: return
            if (entry.connection !== mine) return
            entry.refs--
            if (entry.refs <= 0) {
                held.remove(gateway.url)
                mine.stop()
            }
        }
    }

    /** How many other gateways have a socket open now, for the relay's status. */
    val openCount: Int get() = held.size
}
