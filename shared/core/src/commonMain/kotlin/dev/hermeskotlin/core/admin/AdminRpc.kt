package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.chat.asObjectList
import dev.hermeskotlin.core.chat.boolean
import dev.hermeskotlin.core.chat.int
import dev.hermeskotlin.core.chat.string
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The live connection's client when it's to [gateway]; refused otherwise, so nothing typed for one gateway (a
 * prompt, a steer, a master password) ever reaches the next.
 */
internal fun GatewayConnection.clientFor(gateway: GatewayUrl): JsonRpcClient =
    (state.value as? ConnectionState.Connected)?.takeIf { it.gateway == gateway }?.client
        ?: throw RpcException(0, "Not connected to the gateway.")

/** A chat another agent on the gateway's machine keeps (Claude Code, Codex…), as `session.foreign.list` shows it. */
data class ForeignSession(
    val id: String,
    val label: String,
    val title: String,
    val turns: Int,
    val excerpt: String,
)

data class ForeignSessions(val sessions: List<ForeignSession>, val nextOffset: Int?)

/**
 * Bringing other agents' chats on the gateway's machine into Hermes (`session.foreign.*`,
 * tui_gateway/methods_session_foreign.py): list them, and import one as a Hermes chat of the profile.
 */
class ForeignSessionsApi(private val connection: GatewayConnection) {

    suspend fun list(gateway: GatewayUrl, profile: String?, offset: Int = 0, limit: Int = 25): ForeignSessions {
        val reply = connection.clientFor(gateway).request("session.foreign.list", buildJsonObject {
            profile?.let { put("profile", it) }
            put("offset", offset)
            put("limit", limit)
        }) as? JsonObject
        return parseForeign(reply)
    }

    /** Imports [id]; answers the new chat's id and whether it had been imported before. */
    suspend fun import(gateway: GatewayUrl, profile: String?, id: String): Pair<String?, Boolean> {
        val reply = connection.clientFor(gateway).request("session.foreign.import", buildJsonObject {
            profile?.let { put("profile", it) }
            put("id", id)
        }, timeoutMs = 120_000) as? JsonObject
        return reply.string("session_id") to (reply.boolean("already_imported") == true)
    }

    companion object {
        internal fun parseForeign(reply: JsonObject?): ForeignSessions = ForeignSessions(
            sessions = reply?.get("sessions").asObjectList().mapNotNull { row ->
                val id = row.string("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ForeignSession(
                    id = id,
                    label = row.string("label").orEmpty(),
                    title = row.string("title").orEmpty().ifBlank { row.string("label").orEmpty() },
                    turns = row.int("turn_count") ?: 0,
                    excerpt = row.string("excerpt").orEmpty(),
                )
            },
            nextOffset = reply.int("next_offset"),
        )
    }
}

/**
 * The prompts the owner typed on the gateway's machine (`prompt.history.list`, the CLI's and TUI's
 * `.hermes_history`), offered back as composer suggestions. Read only: nothing sent from the app is added. The
 * gateway leaves out anything shaped like a credential, and the app checks again before showing one.
 */
class PromptHistoryApi(private val connection: GatewayConnection) {

    /** Newest first, unique, at most 1000. */
    suspend fun list(gateway: GatewayUrl, profile: String?): List<String> {
        val reply = connection.clientFor(gateway).request("prompt.history.list", buildJsonObject { profile?.let { put("profile", it) } }) as? JsonObject
        return (reply?.get("entries") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            .filterNot(::looksLikeSecret)
    }

    companion object {
        private val SECRET_SHAPES = listOf(
            Regex("""\bsk-[A-Za-z0-9_-]{16,}"""),
            Regex("""\b(?:ghp|gho|ghu|ghs|github_pat)_[A-Za-z0-9_]{20,}"""),
            Regex("""\bxox[abposr]-[A-Za-z0-9-]{10,}"""),
            Regex("""\bAKIA[0-9A-Z]{16}\b"""),
            Regex("""\bAIza[0-9A-Za-z_-]{35}\b"""),
            Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----"""),
            Regex("""\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}"""),
            Regex("""(?i)\b(?:api[_-]?key|token|secret|password|passwd)\s*[:=]\s*\S{6,}"""),
        )

        /** Whether [text] carries something shaped like a key, token or password. */
        fun looksLikeSecret(text: String): Boolean = SECRET_SHAPES.any { it.containsMatchIn(text) }

        /**
         * Up to [limit] history entries that start with (else contain) what's typed, newest first; nothing for
         * fewer than [minChars] characters or once the typed text is already a whole entry.
         */
        fun suggestions(history: List<String>, typed: String, limit: Int = 3, minChars: Int = 2): List<String> {
            val query = typed.trim()
            if (query.length < minChars) return emptyList()
            val starts = history.filter { it.startsWith(query, ignoreCase = true) && it.trim() != query }
            val contains = history.filter { it.contains(query, ignoreCase = true) && it.trim() != query && it !in starts }
            return (starts + contains).distinct().take(limit)
        }
    }
}

/** A running subagent's latest output, as `subagent.tail` reads it from its live transcript. */
data class SubagentTail(val available: Boolean, val text: String, val truncated: Boolean)

/** The rows of a `subagent.tail` answer. */
fun parseSubagentTail(reply: JsonElement?): SubagentTail {
    val obj = reply as? JsonObject
    return SubagentTail(
        available = obj.boolean("available") == true,
        text = obj.string("text").orEmpty(),
        truncated = obj.boolean("truncated") == true,
    )
}
