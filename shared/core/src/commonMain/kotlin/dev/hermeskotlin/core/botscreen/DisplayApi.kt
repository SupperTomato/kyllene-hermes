package dev.hermeskotlin.core.botscreen

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * The app can't reach the gateway, so a call never got there. Not the gateway's answer: the screen may be fine and the
 * link simply down, so a caller can tell "the gateway said no" from "the gateway never heard me".
 */
class GatewayUnreachable : Exception("The gateway isn't connected.")

/**
 * The gateway's bot's-screen calls (`display.*`, tui_gateway/methods_display.py). Each answers for the profile it is
 * given ([profile] null = the launch profile), so one connection serves every bot.
 *
 * A gateway older than the Bot Desktop has no `display.*` at all and answers "method not found": the calls return
 * null, so the app can say the gateway has no screen instead of failing. Any other error is the gateway's own answer
 * (it refuses to stop a screen a human holds) and travels on as an [RpcException]. A call that never reached the
 * gateway raises [GatewayUnreachable]. Ported from Giton22/kyllene PR #319 (MIT).
 */
class DisplayApi(private val connection: GatewayConnection) {

    /** The screen's state: whether it can run, whether it runs, and who holds it. */
    suspend fun status(profile: String?): DisplayStatus? = statusReply(request("display.status", params(profile)), profile)

    /** Starts the screen (idempotent) and answers once the display is published. */
    suspend fun start(profile: String?): DisplayStatus? = statusReply(request("display.start", params(profile), START_TIMEOUT_MS), profile)

    /**
     * Mints a single-use ticket (30 s) for the display stream and the viewer id that goes with it. Passing the
     * [viewerId] of an earlier call on this connection keeps the same identity, so a client that lost the stream
     * comes back to the lease it still holds.
     */
    suspend fun observe(profile: String?, viewerId: String? = null): DisplayTicket? {
        val reply = request("display.observe", params(profile) { if (viewerId != null) put("viewer_id", viewerId) }) as? JsonObject ?: return null
        val ticket = reply.text("ticket") ?: return null
        val viewer = reply.text("viewer_id") ?: return null
        return DisplayTicket(ticket, reply.text("path") ?: DISPLAY_PATH, viewer, reply.toDisplayStatus(profile.orEmpty()))
    }

    /** Takes over: the human named by [viewerId] drives the screen until they hand back. */
    suspend fun acquire(profile: String?, viewerId: String, reason: String = "Taken over in Luna"): DisplayLease? =
        leaseReply(request("display.lease.acquire", params(profile) { put("viewer_id", viewerId); put("reason", reason) }))

    /** Hands back. The gateway refuses (an [RpcException]) unless [viewerId] holds it. */
    suspend fun release(profile: String?, viewerId: String): DisplayLease? =
        leaseReply(request("display.lease.release", params(profile) { put("viewer_id", viewerId) }))

    private suspend fun request(method: String, params: JsonObject, timeoutMs: Long = 30_000): JsonElement? = try {
        client().request(method, params, timeoutMs)
    } catch (e: RpcException) {
        if (e.code == METHOD_NOT_FOUND) null else throw e
    }

    private fun client(): JsonRpcClient = (connection.state.value as? ConnectionState.Connected)?.client ?: throw GatewayUnreachable()

    private fun params(profile: String?, more: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject {
        if (!profile.isNullOrBlank()) put("profile", profile)
        more()
    }

    private fun statusReply(reply: JsonElement?, profile: String?): DisplayStatus? = (reply as? JsonObject)?.toDisplayStatus(profile.orEmpty())

    private fun leaseReply(reply: JsonElement?): DisplayLease? = ((reply as? JsonObject)?.get("lease") as? JsonObject)?.toDisplayLease()

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

    companion object {
        /** The gateway's route for the display stream, beside the socket the app already talks on. */
        const val DISPLAY_PATH = "/api/display/ws"

        /** JSON-RPC's "no such method": the gateway is too old for the bot's screen. */
        const val METHOD_NOT_FOUND = -32601

        /** Starting the screen launches Xvnc and Xfce on the host, which can take a while (PR #321 waited 90 s). */
        const val START_TIMEOUT_MS = 90_000L
    }
}
