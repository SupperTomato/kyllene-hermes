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
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put

/**
 * One key in the profile's `.env`, as `GET /api/env` lists it: never the value, only whether it's set and the
 * gateway's own masked preview of it.
 */
@Serializable
data class EnvKey(
    val name: String = "",
    @SerialName("is_set") val isSet: Boolean = false,
    /** The gateway's masked preview (`sk-…abcd`); shown as is, never a value Herald sends back. */
    @SerialName("redacted_value") val redactedValue: String? = null,
    val description: String = "",
    val category: String = "",
    @SerialName("is_password") val isPassword: Boolean = true,
    val advanced: Boolean = false,
    @SerialName("provider_label") val providerLabel: String = "",
    /** A messaging platform's key, edited with that platform instead. */
    @SerialName("channel_managed") val channelManaged: Boolean = false,
    /** A key the user added by hand, in no catalog. */
    val custom: Boolean = false,
)

/** An OpenAI-compatible endpoint the profile can use, from `GET /api/providers/custom-endpoints`. */
@Serializable
data class CustomEndpoint(
    val id: String = "",
    val name: String = "",
    @SerialName("base_url") val baseUrl: String = "",
    val model: String = "",
    val models: List<String> = emptyList(),
    @SerialName("has_api_key") val hasApiKey: Boolean = false,
    @SerialName("api_key_preview") val apiKeyPreview: String? = null,
    @SerialName("is_current") val isCurrent: Boolean = false,
)

@Serializable
data class CustomEndpoints(val endpoints: List<CustomEndpoint> = emptyList(), val current: CurrentModel = CurrentModel())

@Serializable
data class CurrentModel(val provider: String = "", val model: String = "", @SerialName("base_url") val baseUrl: String = "")

/** What probing an endpoint's `/models` found. */
@Serializable
data class EndpointProbe(
    val ok: Boolean = false,
    val reachable: Boolean = false,
    val message: String? = null,
    val models: List<String> = emptyList(),
)

/** One slot of `GET /api/model/auxiliary`: a side task (vision, compression…) and the model pinned to it. */
@Serializable
data class AuxiliaryTask(
    val task: String = "",
    val provider: String = "auto",
    val model: String = "",
    val label: String? = null,
    val hint: String? = null,
)

@Serializable
data class AuxiliaryModels(val tasks: List<AuxiliaryTask> = emptyList(), val main: CurrentModel = CurrentModel())

/** How a model change went: saved, or held back for the user to confirm a costly model first. */
@Serializable
data class ModelAssignment(
    val ok: Boolean = false,
    @SerialName("confirm_required") val confirmRequired: Boolean = false,
    @SerialName("confirm_message") val confirmMessage: String? = null,
)

/** A provider's pooled keys (`GET /api/credentials/pool`), each only as a short preview. */
@Serializable
data class CredentialPool(val provider: String = "", val entries: List<PooledKey> = emptyList())

@Serializable
data class PooledKey(
    /** 1-based, as removal takes it. */
    val index: Int = 0,
    val label: String = "",
    @SerialName("auth_type") val authType: String = "",
    val source: String = "",
    @SerialName("last_status") val lastStatus: String? = null,
    @SerialName("token_preview") val tokenPreview: String = "",
)

/** A provider that signs in with OAuth (`GET /api/providers/oauth`). */
@Serializable
data class OAuthProvider(
    val id: String = "",
    val name: String = "",
    /** `device_code`, `pkce` or `external` (a CLI on the gateway signs in; not from here). */
    val flow: String = "",
    val status: JsonObject? = null,
    @SerialName("cli_command") val cliCommand: String? = null,
    val disconnectable: Boolean = false,
) {
    val signedIn: Boolean get() = status?.get("logged_in")?.displayText() == "true"
    val canSignInHere: Boolean get() = flow == "device_code" || flow == "pkce"
}

/** A started OAuth sign-in: a code to enter at [verificationUrl], or a page to open and a code to paste back. */
@Serializable
data class OAuthStart(
    @SerialName("session_id") val sessionId: String = "",
    val flow: String = "",
    @SerialName("user_code") val userCode: String? = null,
    @SerialName("verification_url") val verificationUrl: String? = null,
    @SerialName("auth_url") val authUrl: String? = null,
)

@Serializable
data class OAuthPoll(val status: String = "pending", @SerialName("error_message") val errorMessage: String? = null) {
    val pending: Boolean get() = status == "pending" || status == "waiting"
    val approved: Boolean get() = status == "approved" || status == "success" || status == "done"
}

/**
 * Providers, keys and models of a profile (config_env.py, models.py, oauth.py, ops.py): keys are listed masked and
 * only ever written, never read back; custom endpoints, the default and side-task models, pooled keys and OAuth
 * sign-ins. Every write goes to the profile's config and applies from the next chat on.
 */
class ProvidersApi(client: HttpClient) : AdminRest(client) {

    suspend fun envKeys(url: GatewayUrl, profile: String?): ApiResult<List<EnvKey>> =
        getJson<JsonObject>(url, "api/env", profile).map { body -> parseEnvKeys(body) }

    /** Writes [key]; a masked preview is refused by the gateway, so only what the user typed goes. */
    suspend fun setEnvKey(url: GatewayUrl, profile: String?, key: String, value: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/env", profile, buildJsonObject {
            put("key", key)
            put("value", value)
            profile?.let { put("profile", it) }
        })

    suspend fun deleteEnvKey(url: GatewayUrl, profile: String?, key: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/env", profile, buildJsonObject {
            put("key", key)
            profile?.let { put("profile", it) }
        })

    suspend fun customEndpoints(url: GatewayUrl, profile: String?): ApiResult<CustomEndpoints> =
        getJson(url, "api/providers/custom-endpoints", profile)

    /** Probes [baseUrl]`/models` from the gateway, with [apiKey] when given; nothing is saved. */
    suspend fun probeEndpoint(url: GatewayUrl, name: String, baseUrl: String, model: String, apiKey: String?): ApiResult<EndpointProbe> =
        sendJson<JsonObject, EndpointProbe>(url, Verb.Post, "api/providers/custom-endpoints/validate", null, endpointBody(name, baseUrl, model, apiKey, false)) { slow() }

    /** Adds or updates an endpoint; [makeDefault] also points the profile's default model at it. */
    suspend fun saveEndpoint(url: GatewayUrl, profile: String?, name: String, baseUrl: String, model: String, apiKey: String?, makeDefault: Boolean): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/providers/custom-endpoints", profile, endpointBody(name, baseUrl, model, apiKey, makeDefault))

    suspend fun activateEndpoint(url: GatewayUrl, profile: String?, id: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/providers/custom-endpoints/${id.encodeURLPathPart()}/activate", profile, null)

    suspend fun deleteEndpoint(url: GatewayUrl, profile: String?, id: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/providers/custom-endpoints/${id.encodeURLPathPart()}", profile, null)

    suspend fun auxiliaryModels(url: GatewayUrl, profile: String?): ApiResult<AuxiliaryModels> =
        getJson(url, "api/model/auxiliary", profile)

    /**
     * Sets the default model ([task] null) or a side task's. A costly model comes back with
     * [ModelAssignment.confirmRequired]; asking again with [confirmed] saves it.
     */
    suspend fun setModel(url: GatewayUrl, profile: String?, provider: String, model: String, task: String?, confirmed: Boolean): ApiResult<ModelAssignment> =
        sendJson<JsonObject, JsonObject>(url, Verb.Post, "api/model/set", profile, buildJsonObject {
            put("scope", if (task == null) "main" else "auxiliary")
            task?.let { put("task", it) }
            put("provider", provider)
            put("model", model)
            if (confirmed) put("confirm_expensive_model", true)
            profile?.let { put("profile", it) }
        }) { slow() }.map { body ->
            val parsed = AdminJson.decodeFromJsonElement<ModelAssignment>(body)
            // A save answers the new assignment, without `ok`, on some versions: only a held change says so.
            if (parsed.confirmRequired) parsed else parsed.copy(ok = true)
        }

    suspend fun credentialPool(url: GatewayUrl, profile: String?): ApiResult<List<CredentialPool>> =
        getJson<PoolResponse>(url, "api/credentials/pool", profile).map { it.providers }

    suspend fun addPooledKey(url: GatewayUrl, profile: String?, provider: String, apiKey: String, label: String?): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/credentials/pool", profile, buildJsonObject {
            put("provider", provider)
            put("api_key", apiKey)
            label?.takeIf { it.isNotBlank() }?.let { put("label", it) }
        })

    suspend fun removePooledKey(url: GatewayUrl, profile: String?, provider: String, index: Int): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/credentials/pool/${provider.encodeURLPathPart()}/$index", profile, null)

    suspend fun oauthProviders(url: GatewayUrl, profile: String?): ApiResult<List<OAuthProvider>> =
        getJson<OAuthProvidersResponse>(url, "api/providers/oauth", profile).map { it.providers }

    suspend fun startOAuth(url: GatewayUrl, profile: String?, providerId: String): ApiResult<OAuthStart> =
        sendJson<JsonObject, OAuthStart>(url, Verb.Post, "api/providers/oauth/${providerId.encodeURLPathPart()}/start", profile, buildJsonObject { }) { slow() }

    /** The code or callback address a PKCE sign-in's page showed, pasted back. */
    suspend fun submitOAuthCode(url: GatewayUrl, profile: String?, providerId: String, sessionId: String, code: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/providers/oauth/${providerId.encodeURLPathPart()}/submit", profile, buildJsonObject {
            put("session_id", sessionId)
            put("code", code)
        }) { slow() }

    suspend fun pollOAuth(url: GatewayUrl, profile: String?, providerId: String, sessionId: String): ApiResult<OAuthPoll> =
        getJson(url, "api/providers/oauth/${providerId.encodeURLPathPart()}/poll/${sessionId.encodeURLPathPart()}", profile)

    /** Signs the profile out of [providerId]; one the gateway can't sign out says how instead (a 400). */
    suspend fun disconnectOAuth(url: GatewayUrl, profile: String?, providerId: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/providers/oauth/${providerId.encodeURLPathPart()}", profile, null)

    suspend fun cancelOAuth(url: GatewayUrl, sessionId: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/providers/oauth/sessions/${sessionId.encodeURLPathPart()}", null, null)

    private fun endpointBody(name: String, baseUrl: String, model: String, apiKey: String?, makeDefault: Boolean) = buildJsonObject {
        put("name", name)
        put("base_url", baseUrl)
        put("model", model)
        apiKey?.takeIf { it.isNotBlank() }?.let { put("api_key", it) }
        put("make_default", makeDefault)
    }

    @Serializable
    private data class PoolResponse(val providers: List<CredentialPool> = emptyList())

    @Serializable
    private data class OAuthProvidersResponse(val providers: List<OAuthProvider> = emptyList())

    companion object {
        /** `GET /api/env` keys each row by the variable's name; the rows come back sorted, set ones first. */
        internal fun parseEnvKeys(body: JsonObject): List<EnvKey> = body.mapNotNull { (name, row) ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            runCatching { AdminJson.decodeFromJsonElement<EnvKey>(obj).copy(name = name) }.getOrNull()
        }.sortedWith(compareBy<EnvKey>({ !it.isSet }, { it.name }))

        /** A variable name `.env` takes, as the gateway checks it. */
        fun validKeyName(name: String): Boolean = Regex("[A-Za-z_][A-Za-z0-9_]*").matches(name)
    }
}
