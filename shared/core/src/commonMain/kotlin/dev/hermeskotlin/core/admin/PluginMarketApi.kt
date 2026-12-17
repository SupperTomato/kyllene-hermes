package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A plugin in the curated catalog (`GET /api/dashboard/plugins/catalog`), with whether this gateway has it. */
@Serializable
data class CatalogPlugin(
    val name: String = "",
    val title: String = "",
    val description: String = "",
    val maintainer: String = "",
    /** `official`, `verified` or `community`. */
    val tier: String = "community",
    val category: String = "",
    val version: String = "",
    val installed: Boolean = false,
    @SerialName("update_available") val updateAvailable: Boolean = false,
    @SerialName("runtime_status") val runtimeStatus: String? = null,
    @SerialName("capability_summary") val capabilitySummary: String? = null,
) {
    val label: String get() = title.ifBlank { name }
}

/** A plugin the gateway has (`GET /api/dashboard/plugins/hub`). */
@Serializable
data class InstalledPlugin(
    val name: String = "",
    val version: String = "",
    val description: String = "",
    /** `bundled`, `user`, `git`, `project`… */
    val source: String = "",
    /** `enabled`, `disabled` or `inactive`. */
    @SerialName("runtime_status") val runtimeStatus: String = "",
    @SerialName("can_remove") val canRemove: Boolean = false,
    @SerialName("can_update_git") val canUpdate: Boolean = false,
    @SerialName("removed_reason") val removedReason: String? = null,
) {
    val enabled: Boolean get() = runtimeStatus == "enabled"
}

/** What an install or update answered: done, or held for the user to agree to new capabilities or a scan's findings. */
@Serializable
data class PluginChange(
    val ok: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    @SerialName("consent_required") val consentRequired: Boolean = false,
    @SerialName("scan_blocked") val scanBlocked: Boolean = false,
)

@Serializable
data class PluginAutoUpdate(@SerialName("auto_apply") val autoApply: Boolean = false, @SerialName("check_hours") val checkHours: Double? = null)

/**
 * The agent-plugin market (dashboard_ui.py): browse the curated catalog, install from it, and enable, disable,
 * update or remove what's installed, plus automatic updates. An install that would give a plugin new capabilities
 * comes back asking first; Herald then shows it and doesn't retry by itself.
 */
class PluginMarketApi(client: HttpClient) : AdminRest(client) {

    suspend fun catalog(url: GatewayUrl): ApiResult<List<CatalogPlugin>> =
        getJson<CatalogResponse>(url, "api/dashboard/plugins/catalog", null) { slow() }.map { it.entries }

    suspend fun installed(url: GatewayUrl, profile: String?): ApiResult<List<InstalledPlugin>> =
        getJson<HubResponse>(url, "api/dashboard/plugins/hub", profile) { slow() }.map { it.plugins }

    suspend fun install(url: GatewayUrl, catalogName: String): ApiResult<PluginChange> =
        sendJson<JsonObject, PluginChange>(url, Verb.Post, "api/dashboard/agent-plugins/install", null, buildJsonObject {
            put("identifier", "")
            put("catalog_name", catalogName)
            put("enable", true)
        }) { slow() }

    suspend fun setEnabled(url: GatewayUrl, name: String, enabled: Boolean): ApiResult<PluginChange> =
        sendJson<JsonObject, PluginChange>(url, Verb.Post, "api/dashboard/agent-plugins/${name.encodeURLPathPart()}/${if (enabled) "enable" else "disable"}", null, null)

    suspend fun update(url: GatewayUrl, name: String): ApiResult<PluginChange> =
        sendJson<JsonObject, PluginChange>(url, Verb.Post, "api/dashboard/agent-plugins/${name.encodeURLPathPart()}/update", null, buildJsonObject { }) { slow() }

    suspend fun remove(url: GatewayUrl, name: String): ApiResult<PluginChange> =
        sendJson<JsonObject, PluginChange>(url, Verb.Delete, "api/dashboard/agent-plugins/${name.encodeURLPathPart()}", null, null)

    suspend fun updateAll(url: GatewayUrl): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/dashboard/agent-plugins/update-all", null, null) { slow() }

    suspend fun autoUpdate(url: GatewayUrl): ApiResult<PluginAutoUpdate> = getJson(url, "api/dashboard/plugins/auto-update", null)

    suspend fun setAutoUpdate(url: GatewayUrl, enabled: Boolean): ApiResult<PluginAutoUpdate> =
        sendJson<JsonObject, PluginAutoUpdate>(url, Verb.Put, "api/dashboard/plugins/auto-update", null, buildJsonObject { put("enabled", enabled) })

    @Serializable
    private data class CatalogResponse(val entries: List<CatalogPlugin> = emptyList())

    @Serializable
    private data class HubResponse(val plugins: List<InstalledPlugin> = emptyList())
}
