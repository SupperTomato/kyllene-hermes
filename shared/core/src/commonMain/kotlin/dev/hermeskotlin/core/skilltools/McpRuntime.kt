package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.chat.asObjectList
import dev.hermeskotlin.core.chat.boolean
import dev.hermeskotlin.core.chat.int
import dev.hermeskotlin.core.chat.string
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A JSON-RPC call over the live link to one gateway; apart from [GatewayConnection] so tests can fake it. */
fun interface SkillToolsRpc {
    suspend fun request(gateway: GatewayUrl, method: String, params: JsonObject, timeoutMs: Long): JsonElement?

    companion object {
        /** Over the app's one live connection, only while it's to [gateway][request]'s gateway. */
        fun over(connection: GatewayConnection): SkillToolsRpc = SkillToolsRpc { gateway, method, params, timeoutMs ->
            val client = (connection.state.value as? ConnectionState.Connected)?.takeIf { it.gateway == gateway }?.client
                ?: throw RpcException(0, "Not connected to the gateway.")
            client.request(method, params, timeoutMs = timeoutMs)
        }
    }
}

/** One MCP server as the running gateway holds it (`mcp.servers.status`): never connects or probes to answer. */
data class McpRuntimeRow(
    val name: String,
    /** `connected`, `disabled`, `connecting`, `failed`, `lazy` or `configured` (in config, not started). */
    val status: String,
    val tools: Int = 0,
    val connected: Boolean = false,
    val needsAuth: Boolean = false,
)

/** How `reload.mcp` ended: done, refused for want of a yes (`confirm_required`), or cancelled; [message] the gateway's words. */
data class McpReloadResult(val status: String, val message: String?, val unavailable: List<String> = emptyList()) {
    val reloaded: Boolean get() = status == "reloaded"
}

/**
 * The MCP servers' life in the running gateway, over the chat socket (tui_gateway/methods_tools.py): what it has loaded,
 * and loading the config again (`reload.mcp`, the same as `/reload-mcp`). A server switched on or added from the app
 * is only written to config.yaml; the gateway picks it up on a reload.
 */
class McpRuntimeApi(private val rpc: SkillToolsRpc) {

    suspend fun status(gateway: GatewayUrl, profile: String?): List<McpRuntimeRow> {
        val reply = rpc.request(gateway, "mcp.servers.status", buildJsonObject { profile?.let { put("profile", it) } }, 20_000) as? JsonObject
        return parseStatus(reply)
    }

    /**
     * Reloads the profile's MCP servers. [confirmed] is the user's yes from the app's own dialog, sent as the gateway's
     * `confirm` so its `approvals.mcp_reload_confirm` question isn't asked a second time.
     */
    suspend fun reload(gateway: GatewayUrl, sessionId: String?, confirmed: Boolean): McpReloadResult {
        val reply = rpc.request(gateway, "reload.mcp", buildJsonObject {
            sessionId?.let { put("session_id", it) }
            if (confirmed) put("confirm", true)
        }, 120_000) as? JsonObject
        return McpReloadResult(
            status = reply.string("status") ?: "reloaded",
            message = reply.string("message")?.takeIf { it.isNotBlank() },
            unavailable = (reply?.get("unavailable") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
        )
    }

    companion object {
        fun parseStatus(reply: JsonObject?): List<McpRuntimeRow> = reply?.get("servers").asObjectList().mapNotNull { row ->
            val name = row.string("name") ?: return@mapNotNull null
            McpRuntimeRow(
                name = name,
                status = row.string("status") ?: if (row.boolean("connected") == true) "connected" else "configured",
                tools = row.int("tools") ?: 0,
                connected = row.boolean("connected") == true,
                needsAuth = row.boolean("needs_auth") == true,
            )
        }

        /**
         * The servers whose config the running gateway hasn't taken up: switched on (or added) but not started, or
         * switched off but still connected. [configured] is name to switched-on, from `GET /api/mcp/servers`. A server
         * that failed or waits for a sign-in is left out: a reload doesn't fix those.
         */
        fun pending(configured: Map<String, Boolean>, runtime: List<McpRuntimeRow>): List<String> {
            val live = runtime.associateBy { it.name }
            return configured.mapNotNull { (name, on) ->
                val row = live[name]
                when {
                    row == null -> name.takeIf { on }
                    row.needsAuth || row.status == "failed" -> null
                    on && row.status in setOf("disabled", "configured") -> name
                    !on && (row.connected || row.status == "connected") -> name
                    else -> null
                }
            }.sorted()
        }
    }
}
