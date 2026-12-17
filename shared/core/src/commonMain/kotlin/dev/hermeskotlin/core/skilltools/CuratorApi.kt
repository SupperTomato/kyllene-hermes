package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.admin.AdminAck
import dev.hermeskotlin.core.admin.AdminActionStart
import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Instant

/**
 * Hermes's skill curator as `GET /api/curator` reports it (hermes_cli/web_routers/status.py): the background pass that
 * archives stale agent-made skills and, with [consolidate][CuratorApi.consolidate] on, merges and rewrites them.
 */
@Serializable
data class CuratorStatus(
    val enabled: Boolean = true,
    val paused: Boolean = false,
    @SerialName("interval_hours") val intervalHours: Double? = null,
    /** ISO time of the last pass (`.curator_state`); null before the first. */
    @SerialName("last_run_at") val lastRunAt: String? = null,
    @SerialName("min_idle_hours") val minIdleHours: Double? = null,
    @SerialName("stale_after_days") val staleAfterDays: Int? = null,
    @SerialName("archive_after_days") val archiveAfterDays: Int? = null,
) {
    /** What the curator is doing, for the card's state line. */
    val state: CuratorState
        get() = when {
            !enabled -> CuratorState.Off
            paused -> CuratorState.Paused
            else -> CuratorState.Active
        }

    /** [lastRunAt] in epoch seconds, or null when there's none or it isn't a time Kotlin reads. */
    val lastRunEpochSeconds: Double?
        get() = lastRunAt?.let { raw -> curatorParseTime(raw) }
}

enum class CuratorState { Active, Paused, Off }

/** An ISO time from Python's `isoformat()` (offset or `Z`; a bare one is read as UTC) in epoch seconds. */
internal fun curatorParseTime(raw: String): Double? {
    val text = raw.trim().takeIf { it.isNotEmpty() } ?: return null
    val withZone = if (Regex("""(Z|[+-]\d{2}:?\d{2})$""").containsMatchIn(text)) text else "${text}Z"
    return runCatching { Instant.parse(withZone).toEpochMilliseconds() / 1000.0 }.getOrNull()
}

/**
 * The curator's controls through the dashboard: its status, pausing it, a run now (a background `hermes curator run`
 * the app follows through `GET /api/actions/curator-run/status`), and `curator.consolidate`, the AI merge pass, which
 * lives in config.yaml.
 */
class CuratorApi(client: HttpClient) : AdminRest(client) {

    suspend fun status(url: GatewayUrl, profile: String?): ApiResult<CuratorStatus> = getJson(url, "api/curator", profile)

    suspend fun setPaused(url: GatewayUrl, profile: String?, paused: Boolean): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/curator/paused", profile, buildJsonObject { put("paused", paused) })

    /** Starts a pass; the gateway names the action (`curator-run`) to follow. */
    suspend fun run(url: GatewayUrl, profile: String?): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/curator/run", profile, null)

    /** Whether the AI merge pass is on (`curator.consolidate`, off when unset). */
    suspend fun consolidate(url: GatewayUrl, profile: String?): ApiResult<Boolean> =
        getJson<JsonObject>(url, "api/config", profile).map { config -> consolidateOf(config) }

    suspend fun setConsolidate(url: GatewayUrl, profile: String?, on: Boolean): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/config", profile, consolidateBody(on, profile))

    companion object {
        /** The name `POST /api/curator/run` gives its action. */
        const val RUN_ACTION = "curator-run"

        internal fun consolidateOf(config: JsonObject): Boolean =
            ((config["curator"] as? JsonObject)?.get("consolidate") as? JsonPrimitive)?.booleanOrNull ?: false

        /** `PUT /api/config` deep-merges `config` over the file, so only the one key is sent. */
        internal fun consolidateBody(on: Boolean, profile: String?): JsonObject = buildJsonObject {
            putJsonObject("config") { putJsonObject("curator") { put("consolidate", on) } }
            profile?.let { put("profile", it) }
        }
    }
}
