package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A configured MCP server as `GET /api/mcp/servers` describes it (secrets left out). */
@Serializable
data class McpServerInfo(
    val name: String = "",
    val transport: String = "unknown",
    val url: String? = null,
    val command: String? = null,
    val args: List<String> = emptyList(),
    /** `oauth`, `header`, `none` or null. */
    val auth: String? = null,
    val enabled: Boolean = true,
    /** The include/exclude filter, kept loose: `{include: […]}`, `{exclude: […]}` or nothing. */
    val tools: JsonElement? = null,
    val plugin: String? = null,
    val description: String? = null,
) {
    val target: String get() = url ?: listOfNotNull(command, args.joinToString(" ").takeIf { it.isNotBlank() }).joinToString(" ")
    val fromPlugin: Boolean get() = plugin != null
    val remote: Boolean get() = url != null

    /** The tools left out by the filter, for one written as an exclude list. */
    val excludedTools: Set<String> get() = filterList("exclude")

    /** The tools let through, when the filter is an include list; null when there's none. */
    val includedTools: Set<String>? get() = (tools as? JsonObject)?.get("include")?.let { filterList("include") }

    private fun filterList(key: String): Set<String> =
        ((tools as? JsonObject)?.get(key) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }?.toSet().orEmpty()
}

/** What adding a server needs: a URL for a remote one, or a command (and its arguments and env) to start. */
data class McpServerDraft(
    val name: String,
    val url: String? = null,
    val command: String? = null,
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    /** `oauth` to sign in through the browser after, `header` with [bearerToken], or null for none. */
    val auth: String? = null,
    val bearerToken: String? = null,
)

/** An MCP OAuth sign-in on the gateway: open [authorizationUrl], then poll until approved or failed. */
@Serializable
data class McpOAuthFlow(
    @SerialName("flow_id") val flowId: String = "",
    @SerialName("server_name") val serverName: String = "",
    /** `starting`, `authorization_required`, `approved` or `error`. */
    val status: String = "starting",
    @SerialName("authorization_url") val authorizationUrl: String? = null,
    val error: String? = null,
) {
    val done: Boolean get() = status == "approved" || status == "error"
}

/** A curated catalog entry, when the gateway still has a catalog (it was removed later; then the list is empty). */
@Serializable
data class McpCatalogEntry(
    val name: String = "",
    val description: String = "",
    val transport: String = "",
    @SerialName("auth_type") val authType: String = "none",
    /** Keys the entry needs in `.env` before it can start. */
    @SerialName("required_env") val requiredEnv: List<McpCatalogEnv> = emptyList(),
    val installed: Boolean = false,
)

@Serializable
data class McpCatalogEnv(val name: String = "", val prompt: String = "", val required: Boolean = true)

@Serializable
data class McpProbe(val ok: Boolean = false, val error: String? = null, val tools: List<McpToolInfo> = emptyList())

@Serializable
data class McpToolInfo(val name: String = "", val description: String = "")

/**
 * Adding, removing and signing in to MCP servers (mcp.py), beyond the switch and test [dev.hermeskotlin.core.capabilities.CapabilitiesApi]
 * has: a server from a URL or a command, browser OAuth through the gateway's own callback, and which of its tools
 * the agent gets. A plugin's servers can't be changed from here.
 */
class McpAdminApi(client: HttpClient) : AdminRest(client) {

    suspend fun servers(url: GatewayUrl, profile: String?): ApiResult<List<McpServerInfo>> =
        getJson<ServersResponse>(url, "api/mcp/servers", profile).map { it.servers }

    suspend fun add(url: GatewayUrl, profile: String?, draft: McpServerDraft): ApiResult<McpServerInfo> =
        sendJson<JsonObject, McpServerInfo>(url, Verb.Post, "api/mcp/servers", profile, addBody(draft, profile))

    suspend fun remove(url: GatewayUrl, profile: String?, name: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/mcp/servers/${name.encodeURLPathPart()}", profile, null)

    /** Connects and lists the server's tools; [refresh] skips a live server's cached list. */
    suspend fun probe(url: GatewayUrl, profile: String?, name: String): ApiResult<McpProbe> =
        sendJson<JsonObject, McpProbe>(url, Verb.Post, "api/mcp/servers/${name.encodeURLPathPart()}/test", profile, null) { slow() }

    /** Only [excluded] are left out; an empty set clears the filter. */
    suspend fun setExcludedTools(url: GatewayUrl, profile: String?, name: String, excluded: Set<String>): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/mcp/servers/${name.encodeURLPathPart()}/tools", profile, buildJsonObject {
            putJsonArray("exclude") { excluded.sorted().forEach { add(JsonPrimitive(it)) } }
            profile?.let { put("profile", it) }
        })

    /**
     * Writes the server's whole tool filter: an include list (only those tools) when [include] is set, else an
     * exclude list. The other list goes, as the gateway writes the filter whole.
     */
    suspend fun setToolsFilter(url: GatewayUrl, profile: String?, name: String, include: Set<String>?, exclude: Set<String>): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/mcp/servers/${name.encodeURLPathPart()}/tools", profile, buildJsonObject {
            if (include != null) putJsonArray("include") { include.sorted().forEach { add(JsonPrimitive(it)) } }
            else putJsonArray("exclude") { exclude.sorted().forEach { add(JsonPrimitive(it)) } }
            profile?.let { put("profile", it) }
        })

    /** Starts the server's OAuth on the gateway, which answers once it has the page to open. */
    suspend fun startOAuth(url: GatewayUrl, profile: String?, name: String): ApiResult<McpOAuthFlow> =
        sendJson<JsonObject, McpOAuthFlow>(url, Verb.Post, "api/mcp/servers/${name.encodeURLPathPart()}/auth", profile, null) { slow() }

    suspend fun oauthFlow(url: GatewayUrl, profile: String?, flowId: String): ApiResult<McpOAuthFlow> =
        getJson(url, "api/mcp/oauth/flows/${flowId.encodeURLPathPart()}", profile)

    suspend fun cancelOAuth(url: GatewayUrl, profile: String?, flowId: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/mcp/oauth/flows/${flowId.encodeURLPathPart()}", profile, null)

    /** The curated catalog; empty on gateways that dropped it. */
    suspend fun catalog(url: GatewayUrl, profile: String?): ApiResult<List<McpCatalogEntry>> =
        getJson<CatalogResponse>(url, "api/mcp/catalog", profile).map { it.entries }

    /** Installs a catalog entry; a gateway without the catalog answers 410 with how to add the server instead. */
    suspend fun installFromCatalog(url: GatewayUrl, profile: String?, name: String, env: Map<String, String>): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/mcp/catalog/install", profile, buildJsonObject {
            put("name", name)
            if (env.isNotEmpty()) putJsonObject("env") { env.forEach { (k, v) -> put(k, v) } }
            profile?.let { put("profile", it) }
        }) { slow() }

    @Serializable
    private data class ServersResponse(val servers: List<McpServerInfo> = emptyList())

    @Serializable
    private data class CatalogResponse(val entries: List<McpCatalogEntry> = emptyList())

    companion object {
        /** The body `POST /api/mcp/servers` takes (`MCPServerCreate`); blank parts are left out. */
        internal fun addBody(draft: McpServerDraft, profile: String?): JsonObject = buildJsonObject {
            put("name", draft.name.trim())
            draft.url?.trim()?.takeIf { it.isNotEmpty() }?.let { put("url", it) }
            draft.command?.trim()?.takeIf { it.isNotEmpty() }?.let { put("command", it) }
            if (draft.args.isNotEmpty()) putJsonArray("args") { draft.args.forEach { add(JsonPrimitive(it)) } }
            if (draft.env.isNotEmpty()) putJsonObject("env") { draft.env.forEach { (k, v) -> put(k, v) } }
            draft.auth?.let { put("auth", it) }
            draft.bearerToken?.takeIf { it.isNotBlank() }?.let { put("bearer_token", it) }
            profile?.let { put("profile", it) }
        }

        /** Splits a typed command line into the command and its arguments, honouring simple quotes. */
        fun splitCommand(line: String): List<String> {
            val out = mutableListOf<String>()
            val word = StringBuilder()
            var quote: Char? = null
            var inWord = false
            for (ch in line) {
                when {
                    quote != null && ch == quote -> quote = null
                    quote != null -> word.append(ch)
                    ch == '"' || ch == '\'' -> { quote = ch; inWord = true }
                    ch.isWhitespace() -> if (inWord) { out += word.toString(); word.clear(); inWord = false }
                    else -> { word.append(ch); inWord = true }
                }
            }
            if (inWord) out += word.toString()
            return out
        }

        /** `KEY=value` lines into a map; lines without `=` are skipped. */
        fun parseEnvLines(text: String): Map<String, String> = text.lines().mapNotNull { line ->
            val trimmed = line.trim()
            val eq = trimmed.indexOf('=')
            if (eq <= 0) null else trimmed.substring(0, eq).trim() to trimmed.substring(eq + 1).trim()
        }.toMap()
    }
}
