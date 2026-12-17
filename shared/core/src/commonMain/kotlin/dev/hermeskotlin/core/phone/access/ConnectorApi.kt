package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

/** `GET /setup`: the protocol the connector speaks and the profiles it serves (absent from older plugins). */
@Serializable
data class ConnectorSetup(
    @SerialName("protocol_version") val protocolVersion: Int = 0,
    @SerialName("plugin_version") val pluginVersion: String? = null,
    val state: String? = null,
    val profiles: List<String>? = null,
)

/** One calendar shared with an agent (`DeviceCalendarScope`): new events may go only to a [writable] one. */
@Serializable
data class ConnectorCalendar(val id: String, val title: String, val writable: Boolean = false)

/** What an agent may touch within its grants (`DeviceScope`). */
@Serializable
data class ConnectorScope(
    @SerialName("calendar_ids") val calendarIds: List<String> = emptyList(),
    val calendars: List<ConnectorCalendar> = emptyList(),
    @SerialName("health_metrics") val healthMetrics: List<String> = emptyList(),
    @SerialName("health_write_metrics") val healthWriteMetrics: List<String> = emptyList(),
    @SerialName("contact_fields") val contactFields: List<String> = emptyList(),
)

/** `PUT /devices/{id}`'s body (`DeviceRegistration`). [token] is this phone's secret: never shown or logged. */
@Serializable
data class ConnectorRegistration(
    val name: String,
    val grants: List<String>,
    val token: String,
    val scope: ConnectorScope,
    val features: List<String> = emptyList(),
) {
    override fun toString(): String = "ConnectorRegistration(name=$name, grants=$grants, scope=$scope, features=$features)"
}

/** A request the agent queued for the phone, as `POST /pending` hands it out with its [lease]. */
@Serializable
data class ConnectorRequest(
    val id: String,
    val profile: String = "",
    @SerialName("device_id") val deviceId: String? = null,
    val operation: String,
    val arguments: JsonObject = JsonObject(emptyMap()),
    val status: String = "",
    @SerialName("created_at") val createdAt: Double = 0.0,
    @SerialName("expires_at") val expiresAt: Double = 0.0,
    val result: JsonObject? = null,
    val lease: String? = null,
)

@Serializable
private data class ConnectorPending(val requests: List<ConnectorRequest> = emptyList())

/** How a phone answers a request (`DeviceResult`): `succeeded`, `unavailable` or `failed`. */
data class ConnectorResult(val status: String, val data: JsonElement? = null, val error: String? = null, val observedAt: String) {
    fun toJson(): JsonObject = buildJsonObject {
        put("status", status)
        if (data != null) put("data", data)
        if (error != null) put("error", error)
        put("observed_at", observedAt)
    }

    companion object {
        const val SUCCEEDED = "succeeded"
        const val UNAVAILABLE = "unavailable"
        const val FAILED = "failed"
    }
}

/** What a connector route answered, as the queue needs to tell it apart. */
sealed interface ConnectorReply<out T> {
    data class Ok<T>(val value: T) : ConnectorReply<T>

    /** 404: no such route (the plugin isn't there) or no such profile. */
    data object Missing : ConnectorReply<Nothing>

    /** 409: the bridge refused, with its reason (expired, revoked, another lease, an invalid registration). */
    data class Refused(val reason: String) : ConnectorReply<Nothing>

    /** 401/403: this phone's id and token match no paired device: register again. */
    data object NotPaired : ConnectorReply<Nothing>

    /** 503 or the network: try again later. */
    data object Busy : ConnectorReply<Nothing>

    /** The dashboard session is gone: the app signs in again, nothing for the queue to do. */
    data object SignedOut : ConnectorReply<Nothing>

    data class Failed(val reason: String) : ConnectorReply<Nothing>
}

/**
 * The official `hermes-mobile-app-connector` plugin's device-access routes (its `openapi.yaml`), which `hermes update`
 * installs on every Hermes: the phone registers its grants and scope per profile, claims the requests the agent's
 * `mobile_*` tools queued (each under a 35-second lease) and posts the answers. The routes that hand out and take
 * requests also check the phone's token, sent in [TOKEN_HEADER]; it is never put in a URL, a log or an error.
 */
class ConnectorApi(private val client: HttpClient) {

    suspend fun setup(gateway: GatewayUrl): ConnectorReply<ConnectorSetup> = reply {
        apiCall { client.get(gateway.resolve(path("setup"))) }.map { lenient.decodeFromString(ConnectorSetup.serializer(), it.bodyAsText()) }
    }

    suspend fun register(gateway: GatewayUrl, deviceId: String, profile: String, registration: ConnectorRegistration): ConnectorReply<Unit> = reply {
        apiCall {
            client.put(gateway.resolve(path("devices/" + deviceId.encodeURLPathPart()))) {
                parameter("profile", profile)
                contentType(ContentType.Application.Json)
                setBody(HermesJson.encodeToJsonElement(ConnectorRegistration.serializer(), registration))
            }
        }.map { }
    }

    /** Claims up to four waiting requests; an empty list when none waits. */
    suspend fun claim(gateway: GatewayUrl, deviceId: String, profile: String, token: String): ConnectorReply<List<ConnectorRequest>> = reply {
        apiCall {
            client.post(gateway.resolve(path("devices/" + deviceId.encodeURLPathPart() + "/pending"))) {
                parameter("profile", profile)
                header(TOKEN_HEADER, token)
            }
        }.map { lenient.decodeFromString(ConnectorPending.serializer(), it.bodyAsText()).requests }
    }

    /** Answers a claimed request under [lease]. A repeated answer is a no-op on the gateway. */
    suspend fun complete(
        gateway: GatewayUrl,
        deviceId: String,
        profile: String,
        token: String,
        requestId: String,
        lease: String,
        result: ConnectorResult,
    ): ConnectorReply<ConnectorRequest> = reply {
        apiCall {
            client.post(gateway.resolve(path("devices/" + deviceId.encodeURLPathPart() + "/results/" + requestId.encodeURLPathPart()))) {
                parameter("profile", profile)
                header(TOKEN_HEADER, token)
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("lease", lease)
                    put("result", result.toJson())
                })
            }
        }.map { lenient.decodeFromString(ConnectorRequest.serializer(), it.bodyAsText()) }
    }

    /** A request's recorded state, as the agent's `mobile_request_result` reads it. */
    suspend fun request(gateway: GatewayUrl, profile: String, requestId: String): ConnectorReply<ConnectorRequest> = reply {
        apiCall {
            client.get(gateway.resolve(path("requests/" + requestId.encodeURLPathPart()))) { parameter("profile", profile) }
        }.map { lenient.decodeFromString(ConnectorRequest.serializer(), it.bodyAsText()) }
    }

    private suspend fun <T> reply(call: suspend () -> ApiResult<T>): ConnectorReply<T> = when (val result = call()) {
        is ApiResult.Success -> ConnectorReply.Ok(result.value)
        is ApiResult.Failed -> when (result.status) {
            404 -> ConnectorReply.Missing
            409 -> ConnectorReply.Refused(result.message)
            401, 403 -> ConnectorReply.NotPaired
            503 -> ConnectorReply.Busy
            else -> ConnectorReply.Failed(result.message)
        }
        is ApiResult.Unavailable -> ConnectorReply.Busy
        // A 401 from the plugin means a missing token, which this client always sends; the dashboard's means signed out.
        ApiResult.SessionExpired -> ConnectorReply.SignedOut
        ApiResult.InvalidCredentials -> ConnectorReply.SignedOut
        ApiResult.RateLimited -> ConnectorReply.Busy
    }

    companion object {
        const val PLUGIN = "hermes-mobile-app-connector"
        const val TOKEN_HEADER = "X-Hermes-Mobile-Device-Token"

        /** The protocol this client speaks (`GET /setup`'s `protocol_version`). */
        const val PROTOCOL = 2

        internal fun path(route: String): String = "api/plugins/$PLUGIN/$route"

        private val lenient = Json(HermesJson) {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}
