package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A messaging platform the gateway can talk on (`GET /api/messaging/platforms`), with its keys masked. */
@Serializable
data class MessagingPlatform(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = false,
    val configured: Boolean = false,
    @SerialName("gateway_running") val gatewayRunning: Boolean = false,
    /** `connected`, `disconnected`, `startup_failed`… as the gateway reports it. */
    val state: String = "",
    @SerialName("error_message") val errorMessage: String? = null,
    @SerialName("env_vars") val envVars: List<PlatformKey> = emptyList(),
)

@Serializable
data class PlatformKey(
    val key: String = "",
    val required: Boolean = false,
    @SerialName("is_set") val isSet: Boolean = false,
    @SerialName("redacted_value") val redactedValue: String? = null,
    val description: String? = null,
)

@Serializable
data class PlatformTest(val ok: Boolean = false, val state: String = "", val message: String = "")

/** Who's waiting to talk to the bot, and who may (`GET /api/pairing`). Codes are never listed. */
@Serializable
data class Pairing(val pending: List<PairingRequest> = emptyList(), val approved: List<PairedUser> = emptyList())

@Serializable
data class PairingRequest(
    val platform: String = "",
    @SerialName("request_id") val requestId: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("user_name") val userName: String = "",
    @SerialName("age_minutes") val ageMinutes: Int = 0,
)

@Serializable
data class PairedUser(
    val platform: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("user_name") val userName: String? = null,
)

/** A Telegram bot being made through the setup service: [deepLink] opens Telegram to create it. */
@Serializable
data class TelegramSetup(
    @SerialName("pairing_id") val pairingId: String = "",
    @SerialName("deep_link") val deepLink: String = "",
    @SerialName("suggested_username") val suggestedUsername: String = "",
    @SerialName("expires_at") val expiresAt: String? = null,
)

@Serializable
data class TelegramSetupStatus(
    /** `waiting` until the bot exists, then `ready`. */
    val status: String = "waiting",
    @SerialName("bot_username") val botUsername: String? = null,
    @SerialName("owner_user_id") val ownerUserId: String? = null,
)

/**
 * The gateway's messaging platforms (messaging.py) and who may message its bots (ops.py `/api/pairing`):
 * switch a platform on, set its keys (write-only), test it, make a Telegram bot from the phone, and approve or
 * revoke the people pairing with it.
 */
class MessagingAdminApi(client: HttpClient) : AdminRest(client) {

    suspend fun platforms(url: GatewayUrl, profile: String?): ApiResult<List<MessagingPlatform>> =
        getJson<PlatformsResponse>(url, "api/messaging/platforms", profile).map { it.platforms }

    /** Turns the platform on or off and writes [env] (typed values only); [clear] empties keys. */
    suspend fun updatePlatform(
        url: GatewayUrl,
        profile: String?,
        id: String,
        enabled: Boolean? = null,
        env: Map<String, String> = emptyMap(),
        clear: List<String> = emptyList(),
    ): ApiResult<AdminAck> = sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/messaging/platforms/${id.encodeURLPathPart()}", profile, buildJsonObject {
        enabled?.let { put("enabled", it) }
        putJsonObject("env") { env.filterValues { it.isNotBlank() }.forEach { (k, v) -> put(k, v) } }
        putJsonArray("clear_env") { clear.forEach { add(JsonPrimitive(it)) } }
        profile?.let { put("profile", it) }
    }) { slow() }

    suspend fun testPlatform(url: GatewayUrl, profile: String?, id: String): ApiResult<PlatformTest> =
        sendJson<JsonObject, PlatformTest>(url, Verb.Post, "api/messaging/platforms/${id.encodeURLPathPart()}/test", profile, null) { slow() }

    suspend fun pairing(url: GatewayUrl, profile: String?): ApiResult<Pairing> = getJson(url, "api/pairing", profile)

    /** Approves a waiting request by its id, or by the one-time [code] the person was sent. */
    suspend fun approve(url: GatewayUrl, profile: String?, platform: String, requestId: String? = null, code: String? = null): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/pairing/approve", profile, buildJsonObject {
            put("platform", platform)
            requestId?.let { put("request_id", it) }
            code?.let { put("code", it.trim()) }
            profile?.let { put("profile", it) }
        })

    suspend fun revoke(url: GatewayUrl, profile: String?, platform: String, userId: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/pairing/revoke", profile, buildJsonObject {
            put("platform", platform)
            put("user_id", userId)
            profile?.let { put("profile", it) }
        })

    suspend fun clearPending(url: GatewayUrl, profile: String?): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/pairing/clear-pending", profile, null)

    suspend fun startTelegram(url: GatewayUrl, botName: String?): ApiResult<TelegramSetup> =
        sendJson<JsonObject, TelegramSetup>(url, Verb.Post, "api/messaging/telegram/onboarding/start", null, buildJsonObject {
            botName?.takeIf { it.isNotBlank() }?.let { put("bot_name", it) }
        }) { slow() }

    suspend fun telegramStatus(url: GatewayUrl, pairingId: String): ApiResult<TelegramSetupStatus> =
        getJson(url, "api/messaging/telegram/onboarding/${pairingId.encodeURLPathPart()}", null) { slow() }

    /** Saves the new bot to the profile and lets [allowedUserIds] (numeric Telegram ids) talk to it. */
    suspend fun applyTelegram(url: GatewayUrl, profile: String?, pairingId: String, allowedUserIds: List<String>): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/messaging/telegram/onboarding/${pairingId.encodeURLPathPart()}/apply", profile, buildJsonObject {
            putJsonArray("allowed_user_ids") { allowedUserIds.forEach { add(JsonPrimitive(it)) } }
            profile?.let { put("profile", it) }
        }) { slow() }

    suspend fun cancelTelegram(url: GatewayUrl, pairingId: String): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/messaging/telegram/onboarding/${pairingId.encodeURLPathPart()}", null, null)

    @Serializable
    private data class PlatformsResponse(val platforms: List<MessagingPlatform> = emptyList())
}
