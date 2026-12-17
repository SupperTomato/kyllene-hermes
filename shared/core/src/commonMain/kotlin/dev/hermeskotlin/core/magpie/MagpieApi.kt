package dev.hermeskotlin.core.magpie

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import dev.hermeskotlin.core.plugins.PluginsApi
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull

/**
 * The Magpie page plugin (`magpie-stats`) on the gateway: what Magpie, the LLM gateway Hermes talks through, did
 * for Hermes. Its routes answer under `api/plugins/magpie-stats/`, signed in as any other dashboard call, and the
 * plugin reads Magpie with Hermes's own key, so the app never holds one.
 *
 * Every reply is a JSON object with the plugin's `schema`, the `fetched_at` time and the `errors` it met while
 * gathering (a part it couldn't read, say), beside its own fields. A reply with errors still carries what it could
 * read. Tabs decode the fields they show with [json], which skips the rest.
 */
class MagpieApi(private val client: HttpClient, private val plugins: PluginsApi) {

    /** Whether the gateway lists the plugin for [profile]. */
    suspend fun installed(url: GatewayUrl, profile: String?): ApiResult<Boolean> =
        plugins.list(url, profile).map { list -> list.any { it.name == PLUGIN } }

    /** GET [route] (`summary`, `usage-traffic`, `library/item`…) with [query]; the reply as JSON. */
    suspend fun get(
        url: GatewayUrl,
        route: String,
        query: Map<String, String> = emptyMap(),
        profile: String? = null,
    ): ApiResult<JsonObject> = apiCall {
        client.get(url.resolve(path(route))) {
            query.forEach { (name, value) -> parameter(name, value) }
            profile?.let { parameter("profile", it) }
        }
    }.map { response -> parseReply(response.bodyAsText()) }

    /** POST [body] to [route] (`cards/use-reset`, `playground/chat`, `playground/speech`); the reply as JSON. */
    suspend fun post(url: GatewayUrl, route: String, body: JsonObject, profile: String? = null): ApiResult<JsonObject> = apiCall {
        client.post(url.resolve(path(route))) {
            profile?.let { parameter("profile", it) }
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    }.map { response -> parseReply(response.bodyAsText()) }

    companion object {
        const val PLUGIN = "magpie-stats"

        /** Reads the plugin's replies: fields the app doesn't know are skipped, nulls and odd values take the defaults. */
        val json: Json = Json(HermesJson) {
            coerceInputValues = true
            isLenient = true
        }

        internal fun path(route: String): String = "api/plugins/$PLUGIN/" + route.trim().trimStart('/')

        /** The reply as an object; anything else (a bare list, an empty body) as an empty one. */
        fun parseReply(text: String): JsonObject =
            runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: JsonObject(emptyMap())
    }
}

/** The plugin's reply format, which each reply names in `schema`; 0 when it doesn't. */
val JsonObject.magpieSchema: Int get() = (this["schema"] as? JsonPrimitive)?.intOrNull ?: 0

/** When the plugin read Magpie for this reply (ISO 8601, UTC), as it says in `fetched_at`. */
val JsonObject.magpieFetchedAt: String? get() = (this["fetched_at"] as? JsonPrimitive)?.contentOrNull

/**
 * What the plugin couldn't read for this reply, from `errors`, each as words: a reply lists them as text, and a
 * list of objects is read by its `message`, `error` or `detail`.
 */
val JsonObject.magpieErrors: List<String>
    get() = (this["errors"] as? JsonArray).orEmpty().mapNotNull { it.asMessage() }.filter { it.isNotBlank() }

private fun JsonElement.asMessage(): String? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> contentOrNull
    is JsonObject -> listOf("message", "error", "detail").firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.contentOrNull } ?: toString()
    is JsonArray -> joinToString(" ") { it.asMessage().orEmpty() }
}

/** Decodes the reply (or a part of it) into [T] with the plugin's lenient [MagpieApi.json]. */
inline fun <reified T> JsonElement.decodeMagpie(): T = MagpieApi.json.decodeFromJsonElement(this)
