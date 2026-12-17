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

/** One webhook subscription as `GET /api/webhooks` lists it (hermes_cli/web_routers/ops.py `_webhook_route_summary`). */
@Serializable
data class WebhookSubscription(
    val name: String = "",
    val description: String = "",
    val events: List<String> = emptyList(),
    /** Where the agent's answer goes: `log`, or a messaging platform (`telegram`, `discord`…). */
    val deliver: String = "log",
    @SerialName("deliver_only") val deliverOnly: Boolean = false,
    val prompt: String = "",
    val script: String = "",
    val skills: List<String> = emptyList(),
    @SerialName("created_at") val createdAt: String? = null,
    /** The address senders post to. */
    val url: String = "",
    /** `generic`, `github`, `gitlab` or `linear`; null on an old route that accepts any scheme. */
    val signature: String? = null,
    @SerialName("secret_set") val secretSet: Boolean = false,
    val enabled: Boolean = true,
    /** Only in the answer to a create (or a secret rotation): the signing secret, shown this once. */
    val secret: String? = null,
)

/** The webhook platform: whether it's on, where it listens, and its subscriptions. */
@Serializable
data class WebhookList(
    val enabled: Boolean = false,
    @SerialName("base_url") val baseUrl: String = "",
    val subscriptions: List<WebhookSubscription> = emptyList(),
)

/** A new subscription (or, under an existing name, its replacement). Blank fields are left out. */
data class WebhookDraft(
    val name: String,
    val description: String = "",
    val prompt: String = "",
    val events: List<String> = emptyList(),
    val skills: List<String> = emptyList(),
    val deliver: String = "log",
    val deliverOnly: Boolean = false,
    val deliverChatId: String = "",
    /** Null keeps a stored pin on a replacement and pins a new route to `generic`. */
    val signature: String? = null,
    val script: String = "",
) {
    /** The name as the gateway stores it: lower case, spaces as hyphens. */
    val normalizedName: String get() = name.trim().lowercase().replace(' ', '-')

    /** Whether the gateway would take [normalizedName] (`^[a-z0-9][a-z0-9_-]*$`). */
    val nameValid: Boolean get() = NAME.matches(normalizedName)

    fun body(): JsonObject = buildJsonObject {
        put("name", normalizedName)
        description.trim().takeIf { it.isNotEmpty() }?.let { put("description", it) }
        put("prompt", prompt.trim())
        put("events", kotlinx.serialization.json.JsonArray(events.map { kotlinx.serialization.json.JsonPrimitive(it.trim()) }.filter { it.content.isNotEmpty() }))
        put("skills", kotlinx.serialization.json.JsonArray(skills.map { kotlinx.serialization.json.JsonPrimitive(it.trim()) }.filter { it.content.isNotEmpty() }))
        put("deliver", deliver.trim().ifEmpty { "log" })
        if (deliverOnly) put("deliver_only", true)
        deliverChatId.trim().takeIf { it.isNotEmpty() }?.let { put("deliver_chat_id", it) }
        signature?.let { put("signature", it) }
        script.trim().takeIf { it.isNotEmpty() }?.let { put("script", it) }
    }

    companion object {
        private val NAME = Regex("^[a-z0-9][a-z0-9_-]*$")

        /** The subscription as it stands, to send again unchanged: a re-create rotates its secret. */
        fun of(sub: WebhookSubscription): WebhookDraft = WebhookDraft(
            name = sub.name,
            description = sub.description,
            prompt = sub.prompt,
            events = sub.events,
            skills = sub.skills,
            deliver = sub.deliver,
            deliverOnly = sub.deliverOnly,
            signature = sub.signature,
            script = sub.script,
        )
    }
}

/**
 * The gateway's webhook subscriptions (`/api/webhooks`, ops.py): each one turns an incoming POST into an agent run
 * with its prompt. Turning the platform on restarts the gateway. A disabled route stays on disk and is refused with
 * 403. Posting a subscription again under its name replaces it and, with no secret given, makes a new secret: that's
 * how a secret is rotated.
 */
class WebhooksApi(client: HttpClient) : AdminRest(client) {

    suspend fun list(url: GatewayUrl, profile: String?): ApiResult<WebhookList> = getJson(url, "api/webhooks", profile)

    /** Turns the webhook platform on; the gateway restarts to load it. */
    suspend fun enablePlatform(url: GatewayUrl, profile: String?): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Post, "api/webhooks/enable", profile, buildJsonObject { })

    /** Creates (or replaces) a subscription; the answer carries its secret, once. */
    suspend fun create(url: GatewayUrl, profile: String?, draft: WebhookDraft): ApiResult<WebhookSubscription> =
        sendJson<JsonObject, WebhookSubscription>(url, Verb.Post, "api/webhooks", profile, draft.body())

    /** Sends [sub] again unchanged with no secret: the gateway makes a new one and answers it. */
    suspend fun rotateSecret(url: GatewayUrl, profile: String?, sub: WebhookSubscription): ApiResult<WebhookSubscription> =
        create(url, profile, WebhookDraft.of(sub))

    suspend fun setEnabled(url: GatewayUrl, profile: String?, name: String, enabled: Boolean): ApiResult<AdminAck> =
        sendJson<JsonObject, AdminAck>(url, Verb.Put, "api/webhooks/${name.encodeURLPathPart()}/enabled", profile, buildJsonObject { put("enabled", enabled) })

    suspend fun delete(url: GatewayUrl, profile: String?, name: String): ApiResult<Unit> =
        sendJson<JsonObject, AdminAck>(url, Verb.Delete, "api/webhooks/${name.encodeURLPathPart()}", profile, null).map { }

    companion object {
        val SIGNATURES = listOf("generic", "github", "gitlab", "linear")

        /** `hermes webhook test <name> [--payload …]`: the gateway signs and posts a test event to the route itself. */
        fun testArgv(name: String, payload: String?): List<String> =
            listOf("webhook", "test", name) + (payload?.trim()?.takeIf { it.isNotEmpty() }?.let { listOf("--payload", it) } ?: emptyList())

        /** The HTTP status `hermes webhook test` printed for the route's answer (`Response (202): …`), or null. */
        fun testStatus(output: String): Int? = Regex("""Response \((\d{3})\)""").find(output)?.groupValues?.get(1)?.toIntOrNull()
    }
}
