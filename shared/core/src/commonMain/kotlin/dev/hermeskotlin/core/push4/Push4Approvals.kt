package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The `luna-approvals` gateway plugin (server-patches/port4-push4): approvals asked from outside a gateway chat, by a
 * script on the gateway's computer (A16, a localhost-only endpoint) or by a terminal Hermes session (R3-32-8, an
 * approval transport). Each waits at least 30 seconds for an answer from the phone and is denied when none comes.
 */
@Serializable
data class Push4OutsideApproval(
    val id: String,
    /** `script` or `cli`. */
    val kind: String,
    val title: String = "",
    val detail: String = "",
    val profile: String? = null,
    @SerialName("created_at") val createdAt: Double = 0.0,
    @SerialName("expires_at") val expiresAt: Double = 0.0,
) {
    val fromTerminal: Boolean get() = kind == CLI

    companion object {
        const val SCRIPT = "script"
        const val CLI = "cli"
    }
}

/** What the plugin says of itself: whether its operator turned each kind on, and what this phone agreed to. */
@Serializable
data class Push4ApprovalsStatus(
    val version: String? = null,
    /** The operator started the localhost endpoint (`LUNA_APPROVALS_SCRIPTS=1`). */
    val scripts: Boolean = false,
    /** The operator turned terminal approvals on (`LUNA_APPROVALS_CLI=1` and the approval transport selected). */
    val cli: Boolean = false,
    @SerialName("phone_scripts") val phoneScripts: Boolean = false,
    @SerialName("phone_cli") val phoneCli: Boolean = false,
)

@Serializable
private data class Push4PendingReply(val requests: List<Push4OutsideApproval> = emptyList())

/** The plugin's dashboard routes, over the signed-in connection. Null answers: the plugin isn't there. */
class Push4ApprovalsApi(private val client: HttpClient) {

    suspend fun status(gateway: GatewayUrl): Push4ApprovalsStatus? =
        (apiCall { client.get(gateway.resolve(path("status"))) }.map { decode(Push4ApprovalsStatus.serializer(), it.bodyAsText()) } as? ApiResult.Success)?.value

    /** Says on the gateway which kinds this phone takes; nothing is asked of the phone for a kind it doesn't. */
    suspend fun consent(gateway: GatewayUrl, scripts: Boolean, cli: Boolean): Push4ApprovalsStatus? =
        (apiCall {
            client.post(gateway.resolve(path("consent"))) {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("scripts", scripts)
                    put("cli", cli)
                })
            }
        }.map { decode(Push4ApprovalsStatus.serializer(), it.bodyAsText()) } as? ApiResult.Success)?.value

    suspend fun pending(gateway: GatewayUrl): List<Push4OutsideApproval>? =
        (apiCall { client.get(gateway.resolve(path("pending"))) }.map { decode(Push4PendingReply.serializer(), it.bodyAsText())?.requests } as? ApiResult.Success)?.value

    /** Allows or denies request [id] once; false when the gateway didn't take it (answered, expired, gone). */
    suspend fun answer(gateway: GatewayUrl, id: String, allow: Boolean): Boolean =
        apiCall {
            client.post(gateway.resolve(path("answer"))) {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("id", id)
                    put("choice", if (allow) "allow" else "deny")
                })
            }
        } is ApiResult.Success

    private fun <T> decode(serializer: KSerializer<T>, text: String): T? = runCatching { lenient.decodeFromString(serializer, text) }.getOrNull()

    companion object {
        const val PLUGIN = "luna-approvals"

        /** The request id a connector push carries for one of this plugin's requests: `luna-approvals:<id>`. */
        const val PUSH_PREFIX = "luna-approvals:"

        fun path(route: String) = "api/plugins/$PLUGIN/$route"
        private val lenient = Json(HermesJson) {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }
}
