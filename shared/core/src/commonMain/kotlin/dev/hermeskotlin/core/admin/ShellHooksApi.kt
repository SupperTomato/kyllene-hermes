package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A shell hook in the profile's config (`hooks:`), as `GET /api/ops/hooks` lists it. */
@Serializable
data class ShellHook(
    val event: String = "",
    val matcher: String? = null,
    val command: String = "",
    val timeout: Int? = null,
    /** On the consent allowlist: without it the hook doesn't fire. */
    val allowed: Boolean = false,
    @SerialName("approved_at") val approvedAt: String? = null,
    /** The script exists and may be run. */
    val executable: Boolean = false,
)

@Serializable
data class ShellHooks(
    val hooks: List<ShellHook> = emptyList(),
    /** The events a hook may be added for (the gateway's `VALID_HOOKS`). */
    @SerialName("valid_events") val validEvents: List<String> = emptyList(),
)

/** One chat's `/rollback` checkpoints on disk. */
@Serializable
data class CheckpointUsage(val session: String = "", val files: Int = 0, val bytes: Long = 0)

@Serializable
data class Checkpoints(val sessions: List<CheckpointUsage> = emptyList(), @SerialName("total_bytes") val totalBytes: Long = 0)

/**
 * Shell hooks (`/api/ops/hooks`, ops.py): commands Hermes runs on its own events (a session ending, a tool call…).
 * Adding one writes config.yaml and, approved, the consent allowlist; removing one revokes its consent too. Both
 * take effect on the next session. Also the file checkpoints `/rollback` keeps, and their size.
 */
class ShellHooksApi(client: HttpClient) : AdminRest(client) {

    suspend fun list(url: GatewayUrl, profile: String?): ApiResult<ShellHooks> = getJson(url, "api/ops/hooks", profile)

    /** Adds a hook for [event] that runs [command]; [matcher] narrows it (a tool name pattern). Approved, so it fires. */
    suspend fun add(url: GatewayUrl, profile: String?, event: String, command: String, matcher: String?, timeout: Int?): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/ops/hooks", profile, addBody(event, command, matcher, timeout))

    suspend fun remove(url: GatewayUrl, profile: String?, event: String, command: String): ApiResult<Unit> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/ops/hooks", profile, buildJsonObject {
            put("event", event)
            put("command", command)
        }).map { }

    suspend fun checkpoints(url: GatewayUrl, profile: String?): ApiResult<Checkpoints> = getJson(url, "api/ops/checkpoints", profile)

    companion object {
        internal fun addBody(event: String, command: String, matcher: String?, timeout: Int?): JsonObject = buildJsonObject {
            put("event", event.trim())
            put("command", command.trim())
            matcher?.trim()?.takeIf { it.isNotEmpty() }?.let { put("matcher", it) }
            timeout?.takeIf { it > 0 }?.let { put("timeout", it) }
            put("approve", true)
        }
    }
}
