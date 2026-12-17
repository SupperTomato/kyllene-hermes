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
    /** `claude` or `codex`. */
    val source: String = "",
    /** The folder it ran in on the gateway's machine. */
    val cwd: String? = null,
    /** Last written, epoch seconds. */
    val modified: Double? = null,
)

data class ForeignSessions(val sessions: List<ForeignSession>, val nextOffset: Int?, val unreadable: Int = 0)

/** One turn of a foreign chat as `session.foreign.preview` shows it. */
data class ForeignTurn(val role: String, val content: String)

/** The tail of a foreign chat before it's imported; [alreadyImported] is the Hermes chat it became, if it was. */
data class ForeignPreview(val turns: List<ForeignTurn>, val total: Int, val truncated: Boolean, val alreadyImported: String?, val cwd: String?)

/**
 * Bringing other agents' chats on the gateway's machine into Hermes (`session.foreign.*`,
 * tui_gateway/methods_session_foreign.py): list them, and import one as a Hermes chat of the profile.
 */
class ForeignSessionsApi(private val connection: GatewayConnection) {

    /** One page; [source] `claude` or `codex` narrows it, null lists both. */
    suspend fun list(gateway: GatewayUrl, profile: String?, offset: Int = 0, limit: Int = 25, source: String? = null): ForeignSessions {
        val reply = connection.clientFor(gateway).request("session.foreign.list", buildJsonObject {
            profile?.let { put("profile", it) }
            source?.let { put("source", it) }
            put("offset", offset)
            put("limit", limit)
        }, timeoutMs = 60_000) as? JsonObject
        return parseForeign(reply)
    }

    /** The last turns of [id] (at most 40, each cut at 8000 characters by the gateway). */
    suspend fun preview(gateway: GatewayUrl, profile: String?, id: String): ForeignPreview {
        val reply = connection.clientFor(gateway).request("session.foreign.preview", buildJsonObject {
            profile?.let { put("profile", it) }
            put("id", id)
        }, timeoutMs = 60_000) as? JsonObject
        return parsePreview(reply)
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
                    source = row.string("source").orEmpty(),
                    cwd = row.string("cwd")?.takeIf { it.isNotBlank() },
                    modified = (row["mtime"] as? JsonPrimitive)?.content?.toDoubleOrNull(),
                )
            },
            nextOffset = reply.int("next_offset"),
            unreadable = reply.int("unreadable") ?: 0,
        )

        internal fun parsePreview(reply: JsonObject?): ForeignPreview = ForeignPreview(
            turns = reply?.get("messages").asObjectList().map { ForeignTurn(it.string("role").orEmpty(), it.string("content").orEmpty()) },
            total = reply.int("total") ?: 0,
            truncated = reply.boolean("truncated") == true,
            alreadyImported = reply.string("already_imported")?.takeIf { it.isNotBlank() },
            cwd = reply.string("cwd")?.takeIf { it.isNotBlank() },
        )

        /** [sessions] whose title, label, folder or excerpt has [query] in it; all of them for a blank query. */
        fun search(sessions: List<ForeignSession>, query: String): List<ForeignSession> {
            val q = query.trim()
            if (q.isEmpty()) return sessions
            return sessions.filter { s -> listOf(s.title, s.label, s.cwd.orEmpty(), s.excerpt).any { it.contains(q, ignoreCase = true) } }
        }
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
