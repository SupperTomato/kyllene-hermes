package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** `GET /api/memory`: the active memory provider, every one Hermes found, and the built-in memory's file sizes. */
@Serializable
data class MemoryStatus(
    /** Empty for the built-in memory alone. */
    val active: String = "",
    val providers: List<MemoryProvider> = emptyList(),
    @SerialName("builtin_files") val builtinFiles: Map<String, Long> = emptyMap(),
)

@Serializable
data class MemoryProvider(
    val name: String = "",
    val description: String = "",
    val available: Boolean = false,
    val configured: Boolean = false,
    /** `ready`, `needs_config`, `unavailable` or `missing`; only a ready one can be switched on. */
    val status: String = "",
)

/** One setting of a provider's config form (`GET /api/memory/providers/{name}/config`). */
@Serializable
data class MemoryField(
    val key: String = "",
    val label: String = "",
    /** `secret`, `boolean`, `integer`, `select` or text. */
    val kind: String = "text",
    val description: String = "",
    val placeholder: String = "",
    val required: Boolean = false,
    /** The stored value; a secret's is never sent, only [isSet]. */
    val value: JsonElement? = null,
    @SerialName("is_set") val isSet: Boolean = false,
    val options: List<MemoryOption> = emptyList(),
) {
    val secret: Boolean get() = kind == "secret"
    val text: String get() = value?.displayText().orEmpty()
}

@Serializable
data class MemoryOption(val value: String = "", val label: String = "")

@Serializable
data class MemoryProviderConfig(val name: String = "", val label: String = "", val fields: List<MemoryField> = emptyList())

/**
 * The profile's memory provider (ops.py, memory_providers.py): which one is on, its settings, installing what it
 * needs, and erasing the built-in memory files. A provider's own OAuth (memory_oauth.py) opens a browser on the
 * gateway's machine, so it isn't offered from here.
 */
class MemoryAdminApi(client: HttpClient) : AdminRest(client) {

    suspend fun status(url: GatewayUrl, profile: String?): ApiResult<MemoryStatus> = getJson(url, "api/memory", profile)

    /** Switches to [provider], or back to the built-in memory alone with an empty name. */
    suspend fun setProvider(url: GatewayUrl, profile: String?, provider: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/memory/provider", profile, buildJsonObject { put("provider", provider) })

    suspend fun config(url: GatewayUrl, profile: String?, name: String): ApiResult<MemoryProviderConfig> =
        getJson(url, "api/memory/providers/${name.encodeURLPathPart()}/config", profile)

    /**
     * Saves [values] and makes [name] the active provider; a secret left blank keeps what's stored, so only typed
     * secrets go.
     */
    suspend fun saveConfig(url: GatewayUrl, profile: String?, name: String, values: Map<String, String>): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/memory/providers/${name.encodeURLPathPart()}/config", profile, buildJsonObject {
            putJsonObject("values") { values.forEach { (k, v) -> put(k, JsonPrimitive(v)) } }
        })

    /** Installs what the provider needs (its Python packages) on the gateway. */
    suspend fun setUp(url: GatewayUrl, profile: String?, name: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/memory/providers/${name.encodeURLPathPart()}/setup", profile, buildJsonObject { putJsonObject("values") { } }) { slow() }

    /** Deletes the built-in memory files: [target] `all`, `memory` (MEMORY.md) or `user` (USER.md). */
    suspend fun reset(url: GatewayUrl, profile: String?, target: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/memory/reset", profile, buildJsonObject { put("target", target) })
}
