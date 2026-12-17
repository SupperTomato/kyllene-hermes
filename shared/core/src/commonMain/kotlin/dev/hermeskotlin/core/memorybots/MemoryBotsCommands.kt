package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Runs one of the gateway's own commands (`/memory pending`, `/skills approve <id>`) for a profile and gives back
 * what it printed. Null when the gateway doesn't have the command (an older Hermes). Apart from the socket so
 * tests can fake it.
 */
fun interface MemoryBotsCommandRunner {
    suspend fun run(profile: String?, name: String, arg: String): String?
}

/**
 * [MemoryBotsCommandRunner] over the live connection, the way the source app runs `/memory pending` "through a
 * gateway session": `command.dispatch` names the profile and needs no chat (tui_gateway/methods_tools.py). A
 * session-authority gateway runs commands only in a chat, so there one hidden chat per profile is opened (titled
 * [COMMAND_CHAT_TITLE], never listed) and reused while the socket lasts.
 */
class MemoryBotsGatewayCommands(private val connection: GatewayConnection) : MemoryBotsCommandRunner {
    private val opening = Mutex()
    private var chats: Pair<JsonRpcClient, MutableMap<String, String>>? = null

    override suspend fun run(profile: String?, name: String, arg: String): String? {
        val rpc = (connection.state.value as? ConnectionState.Connected)?.client
            ?: throw RpcException(0, "Not connected to the gateway.")
        val reply = try {
            if (rpc.sessionAuthority) dispatch(rpc, name, arg, profile, chat(rpc, profile)) else dispatch(rpc, name, arg, profile, null)
        } catch (e: RpcException) {
            if (e.code == NOT_A_COMMAND || e.reason == UNSUPPORTED_COMMAND || e.message == UNSUPPORTED_COMMAND) return null
            if (rpc.sessionAuthority && (e.reason == NOT_FOUND || e.message == NOT_FOUND)) {
                forget(rpc, profile)
                dispatch(rpc, name, arg, profile, chat(rpc, profile))
            } else {
                throw e
            }
        }
        val obj = reply as? JsonObject ?: return null
        return (obj["output"] as? JsonPrimitive)?.contentOrNull
    }

    private suspend fun dispatch(rpc: JsonRpcClient, name: String, arg: String, profile: String?, chat: String?) = rpc.request(
        "command.dispatch",
        buildJsonObject {
            put("name", name)
            put("arg", arg)
            profile?.takeIf { it.isNotBlank() }?.let { put("profile", it) }
            chat?.let { put("session_id", it) }
        },
    )

    private suspend fun forget(rpc: JsonRpcClient, profile: String?) = opening.withLock {
        chats?.takeIf { it.first === rpc }?.second?.remove(profile.orEmpty())
    }

    private suspend fun chat(rpc: JsonRpcClient, profile: String?): String = opening.withLock {
        val open = chats?.takeIf { it.first === rpc } ?: (rpc to mutableMapOf<String, String>()).also { chats = it }
        open.second[profile.orEmpty()] ?: run {
            val opened = rpc.request(
                "session.create",
                buildJsonObject {
                    put("title", COMMAND_CHAT_TITLE)
                    put("hidden", true)
                    profile?.takeIf { it.isNotBlank() }?.let { put("profile", it) }
                },
            ) as? JsonObject
            val id = (opened?.get("session_id") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
                ?: throw RpcException(0, "The gateway didn't open a chat for the command.")
            open.second[profile.orEmpty()] = id
            id
        }
    }

    companion object {
        /** The title the hidden chat these commands run in is opened by, on a session-authority gateway. */
        const val COMMAND_CHAT_TITLE = "Kyllene memory review"
        private const val NOT_A_COMMAND = 4018
        private const val NOT_FOUND = "not_found"
        private const val UNSUPPORTED_COMMAND = "unsupported_command"
    }
}
