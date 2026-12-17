package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * The gateway host's health as the chat and the Maintenance page show it (round 3, gateway-events): memory and disk
 * pressure and an out-of-memory restart from `/api/status` (hermes-agent `gateway/memory_status.py`,
 * `gateway/disk_status.py`), live host numbers from `/api/system/stats`, and the config warnings Hermes prints at launch
 * (`/api/config/issues`, `hermes_cli/web_routers/config_env.py`). Read only while what shows them is on screen.
 */
class GevHostApi(client: HttpClient) : AdminRest(client) {
    suspend fun status(url: GatewayUrl, profile: String?): ApiResult<JsonObject> = getJson(url, "api/status", profile)

    suspend fun systemStats(url: GatewayUrl): ApiResult<SystemStats> = getJson(url, "api/system/stats", null)

    suspend fun configIssues(url: GatewayUrl, profile: String?): ApiResult<GevConfigIssues> = getJson(url, "api/config/issues", profile)
}

/** `GET /api/config/issues`: each problem Hermes found in config.yaml. */
@Serializable
data class GevConfigIssues(val issues: List<GevConfigIssue> = emptyList())

/** One config problem: its [severity] (`error`, `warning`), what's wrong and how to fix it. */
@Serializable
data class GevConfigIssue(val severity: String = "warning", val message: String = "", val hint: String? = null) {
    val error: Boolean get() = severity.equals("error", ignoreCase = true)
}

/** The config issues worst first: errors, then warnings, each in the gateway's order. */
fun List<GevConfigIssue>.gevWorstFirst(): List<GevConfigIssue> = sortedBy { if (it.error) 0 else 1 }

/** A pressure reading: `ok`, `elevated`, `critical`, or `unknown` (stale or unreadable, which says nothing). */
enum class GevPressure { Ok, Elevated, Critical, Unknown;
    companion object {
        fun parse(value: String?): GevPressure = when (value?.lowercase()) {
            "ok", "normal", "low" -> Ok
            "elevated", "high", "warning" -> Elevated
            "critical" -> Critical
            else -> Unknown
        }
    }
}

/** What the host banner says, worst first: [DiskCritical] before [MemoryCritical] before [OomRestart] before the elevated ones. */
enum class GevPressureTrigger { DiskCritical, MemoryCritical, OomRestart, DiskElevated, MemoryElevated }

/**
 * The host as the last readings left it: each pressure keeps its last known value through an `unknown` sample (a stale
 * heartbeat neither raises nor clears the banner), the OOM flag with the boot it belongs to.
 */
data class GevHostPressure(
    val memory: GevPressure = GevPressure.Unknown,
    val disk: GevPressure = GevPressure.Unknown,
    val suspectedOom: Boolean = false,
    /** The gateway's current life (`memory.boot_id`), so dismissing one OOM restart doesn't mute the next. */
    val bootId: String? = null,
    val diskFreeMb: Double? = null,
    val memoryAvailableMb: Double? = null,
) {
    /** The worst thing worth a banner, or null when all is well or unknown. */
    val trigger: GevPressureTrigger? get() = when {
        disk == GevPressure.Critical -> GevPressureTrigger.DiskCritical
        memory == GevPressure.Critical -> GevPressureTrigger.MemoryCritical
        suspectedOom -> GevPressureTrigger.OomRestart
        disk == GevPressure.Elevated -> GevPressureTrigger.DiskElevated
        memory == GevPressure.Elevated -> GevPressureTrigger.MemoryElevated
        else -> null
    }

    /** What a dismissal is keyed on: the trigger and, for an OOM restart, the boot. */
    val dismissKey: String? get() = trigger?.let { if (it == GevPressureTrigger.OomRestart) "${it.name}:${bootId.orEmpty()}" else it.name }

    companion object {
        /**
         * [status] (an `/api/status` body) laid over [previous]: a known pressure replaces the last one, an unknown one
         * keeps it. A gateway without the advisory blocks (older Hermes) changes nothing.
         */
        fun reconcile(previous: GevHostPressure, status: JsonObject?): GevHostPressure {
            val memory = status?.get("memory") as? JsonObject
            val disk = status?.get("disk") as? JsonObject
            if (memory == null && disk == null) return previous
            val memoryNow = GevPressure.parse(memory.text("pressure"))
            val diskNow = GevPressure.parse(disk.text("pressure"))
            return GevHostPressure(
                memory = if (memoryNow == GevPressure.Unknown) previous.memory else memoryNow,
                disk = if (diskNow == GevPressure.Unknown) previous.disk else diskNow,
                suspectedOom = if (memory == null) previous.suspectedOom else memory.flag("last_boot_suspected_oom"),
                bootId = memory.text("boot_id") ?: previous.bootId,
                diskFreeMb = disk.number("free_mb") ?: previous.diskFreeMb,
                memoryAvailableMb = memory.number("system_available_mb") ?: previous.memoryAvailableMb,
            )
        }
    }
}

private fun JsonObject?.text(key: String): String? = (this?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun JsonObject?.flag(key: String): Boolean = (this?.get(key) as? JsonPrimitive)?.booleanOrNull == true

private fun JsonObject?.number(key: String): Double? = (this?.get(key) as? JsonPrimitive)?.takeIf { !it.isString }?.contentOrNull?.toDoubleOrNull()

/** The last [capacity] readings of a live number, for a sparkline; oldest first. */
data class GevSeries(val values: List<Double> = emptyList(), val capacity: Int = 40) {
    fun plus(value: Double?): GevSeries = if (value == null) this else copy(values = (values + value).takeLast(capacity))
    val last: Double? get() = values.lastOrNull()
}
