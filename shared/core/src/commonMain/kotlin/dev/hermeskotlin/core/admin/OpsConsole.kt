package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/*
 * The operations console: every dashboard route and RPC method the app has no page for, as a form. The model
 * (methods, typed inputs, host-wide and confidential operations, path/query/body placement) is adapted from
 * 0t2/hermes-talaria-android @3771345e (MIT, Copyright (c) 2026 0t2): app/src/main/java/me/zerot2/talaria/management/
 * Management.kt; the catalogue itself is in OpsCatalogData.kt.
 */

/** The groups of the console, in the order they're shown. */
enum class OpsArea {
    Gateway, Models, Plugins, Connections, Memory, Learning, Library, Schedules, Projects, Git, Boards, Delegation,
    Messaging, Pairing, Profiles, Rooms, Display, Pets, Recovery,
}

enum class OpsMethod { HEAD, GET, POST, PUT, PATCH, DELETE, RPC }

/** How a field's text becomes JSON. */
enum class OpsInput { Text, Integer, Decimal, Boolean, Lines, Integers, Object, Array, Properties, Records, JsonValue, Secret, SecretProperties, SecretObject }

data class OpsField(
    val key: String,
    val label: String,
    val type: OpsInput = OpsInput.Text,
    val required: Boolean = true,
    val initial: String = "",
    val options: List<String> = emptyList(),
    /** Sent on the query string even for a write. */
    val query: Boolean = false,
    /** Nested under this key in the body. */
    val group: String? = null,
) {
    val sensitive: Boolean get() = type == OpsInput.Secret || type == OpsInput.SecretProperties || type == OpsInput.SecretObject

    /** [raw] as the JSON the gateway expects; throws [IllegalArgumentException] for text that isn't that. */
    fun value(raw: String): JsonElement {
        require(options.isEmpty() || raw in options) { "$key: pick one of ${options.joinToString()}" }
        return when (type) {
            OpsInput.Integer -> JsonPrimitive(raw.trim().toLongOrNull() ?: throw IllegalArgumentException("$key: a whole number"))
            OpsInput.Decimal -> JsonPrimitive(raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw IllegalArgumentException("$key: a number"))
            OpsInput.Integers -> JsonArray(raw.lines().filter(String::isNotBlank).map { JsonPrimitive(it.trim().toLongOrNull() ?: throw IllegalArgumentException("$key: whole numbers, one per line")) })
            OpsInput.Boolean -> JsonPrimitive(raw.trim().toBooleanStrictOrNull() ?: throw IllegalArgumentException("$key: true or false"))
            OpsInput.Lines -> JsonArray(raw.lines().map(String::trim).filter(String::isNotEmpty).map(::JsonPrimitive))
            OpsInput.JsonValue -> parse(raw)
            OpsInput.Object, OpsInput.SecretObject -> parse(raw).also { require(it is JsonObject) { "$key: a JSON object" } }
            OpsInput.Array -> parse(raw).also { require(it is JsonArray) { "$key: a JSON list" } }
            OpsInput.Records -> parse(raw).also { require(it is JsonArray && it.all { row -> row is JsonObject }) { "$key: a JSON list of objects" } }
            OpsInput.Properties, OpsInput.SecretProperties -> buildJsonObject {
                val seen = mutableSetOf<String>()
                for (line in raw.lines().filter(String::isNotBlank)) {
                    val cut = line.indexOf('=')
                    require(cut > 0) { "$key: one name=value per line" }
                    val name = line.substring(0, cut).trim()
                    require(name.isNotEmpty() && seen.add(name)) { "$key: one name=value per line" }
                    put(name, JsonPrimitive(line.substring(cut + 1)))
                }
            }
            OpsInput.Text, OpsInput.Secret -> JsonPrimitive(raw)
        }
    }

    private fun parse(raw: String): JsonElement = try {
        Json.parseToJsonElement(raw)
    } catch (e: Exception) {
        throw IllegalArgumentException("$key: not valid JSON")
    }
}

/** A request ready to send: the path with its parts filled in, the body, and the query. */
data class OpsPrepared(val path: String, val body: JsonObject, val query: List<Pair<String, String>>)

/**
 * One operation: [route] is a dashboard path (`/api/…`, `{key}` parts filled from fields) or an RPC method name.
 * [hostWide] ones aren't scoped to the profile. [confidential] ones answer with private data (chats, keys).
 */
data class OpsOperation(
    val label: String,
    val method: OpsMethod,
    val route: String,
    val fields: List<OpsField> = emptyList(),
    val hostWide: Boolean = false,
    val confidential: Boolean = false,
    /** The profile goes in the body rather than on the query. */
    val bodyProfile: Boolean = false,
    /** Sent in every body as it is. */
    val fixed: Map<String, Any> = emptyMap(),
) {
    /** Reads only: GET, HEAD, and RPC methods whose last word says so. Everything else changes something and asks first. */
    val readOnly: Boolean get() = method == OpsMethod.GET || method == OpsMethod.HEAD || (method == OpsMethod.RPC && route.substringAfterLast('.') in READ_VERBS)

    /** What the console lists it as: `GET /api/…` or `rpc session.list`. */
    val signature: String get() = if (method == OpsMethod.RPC) "rpc $route" else "${method.name} $route"

    /**
     * [values] by field key placed as the gateway wants them: into the path, the query (reads and query fields), a
     * group in the body, or the body. Blank optional fields are left out; a blank required one throws.
     */
    fun prepare(values: Map<String, String>, profile: String?): OpsPrepared {
        var path = route
        val body = LinkedHashMap<String, JsonElement>()
        fixed.forEach { (k, v) -> body[k] = v.toJson() }
        val query = mutableListOf<Pair<String, String>>()
        for (field in fields) {
            val raw = values[field.key] ?: field.initial
            if (raw.isBlank()) {
                require(!field.required) { "${field.key}: required" }
                continue
            }
            val token = "{${field.key}}"
            when {
                token in path -> {
                    val parts = if (field.key == "name" && (route.startsWith("/api/dashboard/agent-plugins/") || route.startsWith("/api/dashboard/plugins/"))) raw.split('/') else listOf(raw)
                    require(parts.all { it.isNotEmpty() && it != "." && it != ".." && '/' !in it && '\\' !in it }) { "${field.key}: not a valid name" }
                    path = path.replace(token, parts.joinToString("/") { it.encodeURLPathPart() })
                }
                field.query || method == OpsMethod.GET || method == OpsMethod.HEAD -> {
                    field.value(raw)
                    query += field.key to raw.trim()
                }
                field.group != null -> {
                    val nested = body[field.group] as? JsonObject ?: JsonObject(emptyMap())
                    body[field.group] = JsonObject(nested + (field.key to field.value(raw)))
                }
                else -> body[field.key] = field.value(raw)
            }
        }
        if (!hostWide && profile != null) {
            if (method == OpsMethod.RPC || bodyProfile) body["profile"] = JsonPrimitive(profile) else query += "profile" to profile
        }
        return OpsPrepared(path, JsonObject(body), query)
    }

    companion object {
        private val READ_VERBS = setOf(
            "list", "get", "status", "show", "describe", "info", "preview", "stats", "search", "read", "check", "capabilities",
            "facts", "battery", "ping", "options", "catalog", "history", "tail", "summary", "inspect", "most_recent", "active_list",
        )

        private fun Any.toJson(): JsonElement = when (this) {
            is JsonElement -> this
            is Boolean -> JsonPrimitive(this)
            is Number -> JsonPrimitive(this)
            else -> JsonPrimitive(toString())
        }
    }
}

/** The console's catalogue, by area; only areas with something in them. */
object OpsCatalog {
    val areas: List<Pair<OpsArea, List<OpsOperation>>> by lazy { opsCatalogEntries.sortedBy { it.first.ordinal } }

    val all: List<OpsOperation> get() = opsCatalogEntries.flatMap { it.second }

    /** Operations whose label, route or area has every word of [query] in it. */
    fun search(query: String): List<Pair<OpsArea, OpsOperation>> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return opsCatalogEntries.flatMap { (area, ops) -> ops.map { area to it } }.filter { (area, op) ->
            val hay = "${op.label} ${op.route} ${area.name}".lowercase()
            words.all { it in hay }
        }
    }
}

/**
 * Runs a console operation: REST through the signed-in client, RPC over the live connection. The answer comes back as
 * JSON (an empty body as null; a HEAD's headers as an object).
 */
class OpsRunner(private val client: HttpClient, private val connection: GatewayConnection) {

    suspend fun run(gateway: GatewayUrl, profile: String?, op: OpsOperation, values: Map<String, String>): ApiResult<JsonElement> {
        val prepared = try {
            op.prepare(values, profile)
        } catch (e: IllegalArgumentException) {
            return ApiResult.Failed(400, e.message ?: "Invalid input")
        }
        if (op.method == OpsMethod.RPC) {
            return AdminViewModelRpc.rpc { connection.clientFor(gateway).request(prepared.path, prepared.body, timeoutMs = 120_000) }
        }
        val method = when (op.method) {
            OpsMethod.HEAD -> HttpMethod.Head
            OpsMethod.GET -> HttpMethod.Get
            OpsMethod.POST -> HttpMethod.Post
            OpsMethod.PUT -> HttpMethod.Put
            OpsMethod.PATCH -> HttpMethod.Patch
            OpsMethod.DELETE -> HttpMethod.Delete
            OpsMethod.RPC -> error("handled above")
        }
        val sendsBody = op.method != OpsMethod.GET && op.method != OpsMethod.HEAD && (prepared.body.isNotEmpty() || op.method != OpsMethod.DELETE)
        return apiCall {
            client.request(gateway.resolve(prepared.path.trimStart('/'))) {
                this.method = method
                prepared.query.forEach { (k, v) -> parameter(k, v) }
                if (sendsBody) {
                    contentType(ContentType.Application.Json)
                    setBody(prepared.body)
                }
                timeout {
                    requestTimeoutMillis = AdminRest.SLOW_REQUEST_MS
                    socketTimeoutMillis = AdminRest.SLOW_REQUEST_MS
                }
            }
        }.map { response ->
            if (op.method == OpsMethod.HEAD) {
                buildJsonObject {
                    for (name in listOf("Content-Type", "Content-Length", "Accept-Ranges", "ETag", "Last-Modified")) response.headers[name]?.let { put(name, JsonPrimitive(it)) }
                }
            } else {
                val text = response.bodyAsText()
                if (text.isBlank()) JsonNull else runCatching { Json.parseToJsonElement(text) }.getOrElse { JsonPrimitive(text) }
            }
        }
    }
}

/** An RPC call as an [ApiResult], the way the admin pages read refusals: an unknown method reads as a missing route. */
internal object AdminViewModelRpc {
    suspend fun <T> rpc(block: suspend () -> T): ApiResult<T> = try {
        ApiResult.Success(block())
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: dev.hermeskotlin.core.rpc.RpcException) {
        if (e.code == -32601) ApiResult.Failed(404, "Not Found") else ApiResult.Failed(e.code, e.message)
    } catch (e: Exception) {
        ApiResult.Unavailable(e.message ?: e::class.simpleName ?: "Failed")
    }
}

/** A JSON answer as readable text, indented. */
fun JsonElement.adminPrettyText(): String = AdminPrettyJson.encodeToString(JsonElement.serializer(), this)

private val AdminPrettyJson = kotlinx.serialization.json.Json { prettyPrint = true }
