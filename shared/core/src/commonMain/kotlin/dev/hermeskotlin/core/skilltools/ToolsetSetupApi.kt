package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.admin.AdminAck
import dev.hermeskotlin.core.admin.AdminActionStart
import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** One key a toolset provider needs, and whether the gateway's `.env` has it; its value is never sent back. */
@Serializable
data class ToolsetEnvVar(
    val key: String = "",
    val prompt: String = "",
    /** Where to get the key, when the provider says. */
    val url: String? = null,
    @SerialName("is_set") val isSet: Boolean = false,
)

/** A way to back a toolset (a web search service, a TTS engine…), as `GET …/config` lists it. */
@Serializable
data class ToolsetProvider(
    val name: String = "",
    val badge: String = "",
    val tag: String = "",
    @SerialName("env_vars") val envVars: List<ToolsetEnvVar> = emptyList(),
    /** The install step it needs once picked (`hermes tools post-setup <key>`), if any. */
    @SerialName("post_setup") val postSetup: String? = null,
    @SerialName("requires_nous_auth") val requiresNousAuth: Boolean = false,
    @SerialName("is_active") val isActive: Boolean = false,
    /** `ready`, `needs_keys`, `needs_auth`, `needs_setup`… as the gateway judges it. */
    val status: String = "",
) {
    val ready: Boolean get() = status == "ready"
}

/** A toolset's setup page (`GET /api/tools/toolsets/{name}/config`). */
@Serializable
data class ToolsetConfig(
    val name: String = "",
    @SerialName("has_category") val hasCategory: Boolean = false,
    val providers: List<ToolsetProvider> = emptyList(),
    @SerialName("active_provider") val activeProvider: String? = null,
)

@Serializable
data class ToolsetModel(val id: String = "", val display: String = "", val speed: String = "", val strengths: String = "", val price: String = "")

/** The models a toolset's backend offers (image and video generation), `GET …/models`. */
@Serializable
data class ToolsetModels(
    @SerialName("has_models") val hasModels: Boolean = false,
    val provider: String? = null,
    val models: List<ToolsetModel> = emptyList(),
    val current: String? = null,
    val default: String? = null,
)

/** What `PUT …/env` saved: the keys it wrote, and which of the toolset's keys are now set. */
@Serializable
data class ToolsetEnvSaved(
    val saved: List<String> = emptyList(),
    val skipped: List<String> = emptyList(),
    @SerialName("is_set") val isSet: Map<String, Boolean> = emptyMap(),
)

/**
 * Setting a toolset up from the app, through the dashboard's toolset routes (hermes_cli/web_routers/tools.py): pick
 * its provider, save its keys to the gateway's own `.env`, choose a model, and run its install step. Keys only go one
 * way: the app sends them once and the gateway answers with whether each is set, never the value (`/api/env/reveal`
 * is not used).
 */
class ToolsetSetupApi(client: HttpClient) : AdminRest(client) {

    suspend fun config(url: GatewayUrl, profile: String?, toolset: String): ApiResult<ToolsetConfig> =
        getJson(url, "api/tools/toolsets/${toolset.encodeURLPathPart()}/config", profile) { slow() }

    suspend fun selectProvider(url: GatewayUrl, profile: String?, toolset: String, provider: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/tools/toolsets/${toolset.encodeURLPathPart()}/provider", profile, buildJsonObject {
            put("provider", provider)
            profile?.let { put("profile", it) }
        }) { slow() }

    /** Saves the non-blank [values]; a blank one leaves that key as it was. */
    suspend fun saveKeys(url: GatewayUrl, profile: String?, toolset: String, values: Map<String, String>): ApiResult<ToolsetEnvSaved> =
        sendJson<JsonObject, ToolsetEnvSaved>(url, Verb.Put, "api/tools/toolsets/${toolset.encodeURLPathPart()}/env", profile, keysBody(values, profile))

    /** Removes [key] from the gateway's `.env` (and the copies Hermes keeps of it). */
    suspend fun clearKey(url: GatewayUrl, profile: String?, key: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/env", profile, buildJsonObject {
            put("key", key)
            profile?.let { put("profile", it) }
        })

    suspend fun models(url: GatewayUrl, profile: String?, toolset: String, provider: String?): ApiResult<ToolsetModels> =
        getJson(url, "api/tools/toolsets/${toolset.encodeURLPathPart()}/models", profile) { provider?.let { parameter("provider", it) } }

    suspend fun selectModel(url: GatewayUrl, profile: String?, toolset: String, model: String, provider: String?): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/tools/toolsets/${toolset.encodeURLPathPart()}/model", profile, buildJsonObject {
            put("model", model)
            provider?.let { put("provider", it) }
            profile?.let { put("profile", it) }
        })

    /** Starts the provider's install step; it runs as the gateway's `tools-post-setup` action. */
    suspend fun postSetup(url: GatewayUrl, profile: String?, toolset: String, key: String): ApiResult<AdminActionStart> =
        sendJson<JsonObject, AdminActionStart>(url, Verb.Post, "api/tools/toolsets/${toolset.encodeURLPathPart()}/post-setup", profile, buildJsonObject {
            put("key", key)
            profile?.let { put("profile", it) }
        })

    companion object {
        /** The name `POST …/post-setup` runs its action under. */
        const val POST_SETUP_ACTION = "tools-post-setup"

        internal fun keysBody(values: Map<String, String>, profile: String?): JsonObject = buildJsonObject {
            putJsonObject("env") { values.filterValues { it.isNotBlank() }.forEach { (k, v) -> put(k, v.trim()) } }
            profile?.let { put("profile", it) }
        }
    }
}
