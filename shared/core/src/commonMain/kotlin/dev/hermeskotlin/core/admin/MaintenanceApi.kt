package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** `GET /api/health`: the gateway is up, and the Hermes it runs. */
@Serializable
data class GatewayHealth(
    val ok: Boolean = false,
    val version: String? = null,
    @SerialName("displayVersion") val displayVersion: String? = null,
    val commit: String? = null,
)

/** `GET /api/system/stats` (status.py): the host and the gateway process. Every probe but the identity is optional. */
@Serializable
data class SystemStats(
    val system: String? = null,
    val release: String? = null,
    val arch: String? = null,
    @SerialName("python_version") val pythonVersion: String? = null,
    @SerialName("hermes_version") val hermesVersion: String? = null,
    @SerialName("cpu_count") val cpuCount: Int? = null,
    @SerialName("cpu_percent") val cpuPercent: Double? = null,
    @SerialName("load_avg") val loadAvg: List<Double> = emptyList(),
    @SerialName("uptime_seconds") val uptimeSeconds: Long? = null,
    val memory: Usage? = null,
    val disk: Usage? = null,
    val process: ProcessInfo? = null,
) {
    @Serializable
    data class Usage(val total: Long = 0, val used: Long = 0, val percent: Double? = null)

    @Serializable
    data class ProcessInfo(val pid: Long? = null, val rss: Long? = null, @SerialName("num_threads") val threads: Int? = null)
}

/** `GET /api/hermes/update/check`: whether a newer Hermes is out, and whether this gateway can apply it itself. */
@Serializable
data class UpdateCheck(
    @SerialName("install_method") val installMethod: String = "unknown",
    @SerialName("current_version") val currentVersion: String? = null,
    /** Commits behind: 0 up to date, -1 an unknown count, null when the check couldn't run. */
    val behind: Int? = null,
    @SerialName("update_available") val updateAvailable: Boolean = false,
    /** Only a git install updates in place; the others say how in [updateCommand] and [message]. */
    @SerialName("can_apply") val canApply: Boolean = false,
    @SerialName("channel_selectable") val channelSelectable: Boolean = false,
    @SerialName("update_command") val updateCommand: String? = null,
    val message: String? = null,
    val channel: String? = null,
    val branch: String? = null,
    @SerialName("source_version") val sourceVersion: String? = null,
    val commits: List<UpdateCommit> = emptyList(),
)

@Serializable
data class UpdateCommit(val sha: String = "", val summary: String = "", val author: String? = null, val at: Long? = null)

/** `GET /api/logs`: the last lines of one of the gateway's log files, filtered on the gateway. */
@Serializable
data class GatewayLog(val file: String = "", val lines: List<String> = emptyList())

/**
 * Keeping the gateway itself running from the app: health and host stats, Hermes updates (check, apply, cancel,
 * channel), restart and drain, doctor, the security audit, backups and the log files (actions.py, status.py, ops.py).
 * Starting work answers at once; its progress is read with [actionStatus].
 */
class MaintenanceApi(client: HttpClient) : AdminRest(client) {

    suspend fun health(url: GatewayUrl): ApiResult<GatewayHealth> = getJson(url, "api/health", null)

    suspend fun systemStats(url: GatewayUrl): ApiResult<SystemStats> = getJson(url, "api/system/stats", null)

    /** [force] skips the gateway's day-long cache, as "Check now" does. */
    suspend fun checkUpdate(url: GatewayUrl, profile: String?, force: Boolean): ApiResult<UpdateCheck> =
        getJson(url, "api/hermes/update/check", profile) {
            if (force) parameter("force", true)
            slow()
        }

    /** Starts `hermes update`; `ok = false` with a reason when this install can't update in place. */
    suspend fun startUpdate(url: GatewayUrl): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/hermes/update", null, buildJsonObject { })

    /** Asks the running update to stop; a 409 says there's none. */
    suspend fun cancelUpdate(url: GatewayUrl, actionId: String?): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/hermes/update/cancel", null, buildJsonObject { actionId?.let { put("action_id", it) } })

    /** `stable`, `canary` or `main`, for a git install whose check says [UpdateCheck.channelSelectable]. */
    suspend fun setUpdateChannel(url: GatewayUrl, profile: String?, channel: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/hermes/update/channel", profile, buildJsonObject { put("channel", channel) })

    /** `hermes gateway restart --interrupt`: live chats are cut off. */
    suspend fun restart(url: GatewayUrl, profile: String?): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/gateway/restart", profile, null)

    /** Drain lets running turns finish and takes no new ones; [cancel] takes it back. */
    suspend fun drain(url: GatewayUrl, cancel: Boolean): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/gateway/drain", null, buildJsonObject { put("action", if (cancel) "cancel" else "drain") })

    suspend fun doctor(url: GatewayUrl, profile: String?): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/ops/doctor", profile, null)

    suspend fun securityAudit(url: GatewayUrl, profile: String?): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/ops/security-audit", profile, null)

    /** A zip of the profile's home in its `backups` folder on the gateway; [AdminActionStart.archive] says where. */
    suspend fun backup(url: GatewayUrl, profile: String?): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/ops/backup", profile, buildJsonObject { })

    /** `hermes prompt-size`: how many bytes each part of the system prompt and the tool schemas take. */
    suspend fun promptSize(url: GatewayUrl, profile: String?): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/ops/prompt-size", profile, null)

    /** `hermes config migrate`: moves retired settings in config.yaml to their current names. Changes the file. */
    suspend fun configMigrate(url: GatewayUrl, profile: String?): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/ops/config-migrate", profile, null)

    /** `hermes dump`: a support summary of the install (versions, settings with secrets left out). */
    suspend fun dump(url: GatewayUrl, profile: String?): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/ops/dump", profile, null)

    /** `hermes checkpoints prune`: deletes old `/rollback` checkpoints; their chats can't roll back past them after. */
    suspend fun pruneCheckpoints(url: GatewayUrl, profile: String?): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/ops/checkpoints/prune", profile, null)

    /** [file] is one of [LOG_FILES]; [level] `ALL`, `DEBUG`, `INFO`, `WARNING` or `ERROR`. */
    suspend fun logs(url: GatewayUrl, profile: String?, file: String, lines: Int = 200, level: String? = null, search: String? = null): ApiResult<GatewayLog> =
        getJson(url, "api/logs", profile) {
            parameter("file", file)
            parameter("lines", lines.coerceIn(1, 500))
            level?.takeIf { it.isNotBlank() && it != "ALL" }?.let { parameter("level", it) }
            search?.trim()?.takeIf { it.isNotEmpty() }?.let { parameter("search", it) }
        }

    companion object {
        /** The log files `/api/logs` serves (hermes_cli/logs.py `LOG_FILES`) a gateway keeps. */
        val LOG_FILES = listOf("agent", "errors", "gateway")
        val LOG_LEVELS = listOf("ALL", "DEBUG", "INFO", "WARNING", "ERROR")
        val UPDATE_CHANNELS = listOf("stable", "canary", "main")

        /** The action names the gateway polls these under (`_ACTION_LOG_FILES`). */
        const val ACTION_UPDATE = "hermes-update"
        const val ACTION_RESTART = "gateway-restart"
        const val ACTION_DOCTOR = "doctor"
        const val ACTION_AUDIT = "security-audit"
        const val ACTION_BACKUP = "backup"
        const val ACTION_PROMPT_SIZE = "prompt-size"
        const val ACTION_CONFIG_MIGRATE = "config-migrate"
        const val ACTION_DUMP = "dump"
        const val ACTION_CHECKPOINTS_PRUNE = "checkpoints-prune"
    }
}
