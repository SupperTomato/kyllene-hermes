package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * What a background action on the gateway (`doctor`, `hermes-update`, `backup`…) reports through
 * `GET /api/actions/{name}/status` (hermes_cli/web_routers/actions.py): whether it still runs, how it ended and the
 * tail of its log.
 */
@Serializable
data class AdminActionStatus(
    val name: String = "",
    val running: Boolean = false,
    @SerialName("exit_code") val exitCode: Int? = null,
    val lines: List<String> = emptyList(),
) {
    /** Ended well: stopped with exit code 0. */
    val succeeded: Boolean get() = !running && exitCode == 0
}

/** What starting a background action answers: its name, to poll, and for an update the run's id. */
@Serializable
data class AdminActionStart(
    val ok: Boolean = true,
    val name: String = "",
    @SerialName("action_id") val actionId: String? = null,
    /** Set when the gateway refused to start it (an update on a managed install), with why. */
    val error: String? = null,
    val message: String? = null,
    /** Where the backup lands, for `POST /api/ops/backup`. */
    val archive: String? = null,
)

/**
 * The REST plumbing every gateway-admin API shares: the profile on the query, lenient JSON (the gateway writes null
 * for what it doesn't have), and the action-status read. Every route is one the Hermes dashboard serves; none is
 * called before the user asks for it.
 */
abstract class AdminRest(internal val client: HttpClient) {

    internal suspend inline fun <reified T> getJson(url: GatewayUrl, path: String, profile: String?, crossinline query: HttpRequestBuilder.() -> Unit = {}): ApiResult<T> =
        apiCall {
            client.get(url.resolve(path)) {
                profile(profile)
                query()
            }
        }.map { it.decode<T>() }

    internal suspend inline fun <reified B : Any, reified T> sendJson(
        url: GatewayUrl,
        verb: Verb,
        path: String,
        profile: String?,
        body: B?,
        crossinline extra: HttpRequestBuilder.() -> Unit = {},
    ): ApiResult<T> = apiCall {
        val build: HttpRequestBuilder.() -> Unit = {
            profile(profile)
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            extra()
        }
        when (verb) {
            Verb.Post -> client.post(url.resolve(path), build)
            Verb.Put -> client.put(url.resolve(path), build)
            Verb.Delete -> client.delete(url.resolve(path), build)
        }
    }.map { it.decode<T>() }

    /** The tail of a background action's log and whether it still runs. A 404 means the gateway doesn't know it. */
    suspend fun actionStatus(url: GatewayUrl, name: String, profile: String?, lines: Int = 200, actionId: String? = null): ApiResult<AdminActionStatus> =
        getJson(url, "api/actions/${name.encodeURLPathPart()}/status", profile) {
            parameter("lines", lines.coerceIn(1, 2000))
            actionId?.let { parameter("action_id", it) }
        }

    internal fun HttpRequestBuilder.profile(profile: String?) {
        profile?.takeIf { it.isNotBlank() }?.let { parameter("profile", it) }
    }

    /** A slow route (a probe, an install) may be silent longer than the engine's default read timeout. */
    internal fun HttpRequestBuilder.slow(ms: Long = SLOW_REQUEST_MS) = timeout {
        requestTimeoutMillis = ms
        socketTimeoutMillis = ms
    }

    internal suspend inline fun <reified T> HttpResponse.decode(): T {
        val text = bodyAsText()
        return if (T::class == Unit::class) Unit as T else AdminJson.decodeFromString<T>(text.ifBlank { "{}" })
    }

    enum class Verb { Post, Put, Delete }

    companion object {
        const val SLOW_REQUEST_MS = 120_000L
    }
}

/** The gateway writes `null` for what it doesn't have; that reads as the field's default. */
val AdminJson: Json = Json(HermesJson) { coerceInputValues = true }

/** A loose JSON body for routes whose answer is only `{"ok": true, …}`. */
typealias AdminAck = JsonObject

/** A JSON value as plain text for display: a string's content, anything else as JSON. */
internal fun JsonElement?.displayText(): String? = when (this) {
    null, kotlinx.serialization.json.JsonNull -> null
    is kotlinx.serialization.json.JsonPrimitive -> content
    else -> toString()
}
