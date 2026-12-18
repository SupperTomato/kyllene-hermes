package dev.hermeskotlin.core.replyformats

import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** How handing the approved formats to the gateway went. */
sealed interface ReplyFormatsSync {
    /** The plugin has them: the agent hears of them from the next turn on. */
    data class Sent(val count: Int) : ReplyFormatsSync

    /** The gateway has no kyllene-reply-cards plugin with formats (round 4's patch): the app still draws them. */
    data object PluginMissing : ReplyFormatsSync

    data class Failed(val result: ApiResult<*>) : ReplyFormatsSync
}

/**
 * Hands the reply formats the user approved for a profile to the kyllene-reply-cards plugin
 * (`/api/plugins/kyllene-reply-cards/formats`, server-patches/port4-replies4), which tells the agent about them on
 * each turn. Only on the user's own action (approving, turning one on or off, removing, "Tell Hermes"): nothing here
 * runs in the background, and nothing is sent but the formats themselves.
 */
class ReplyFormatsPluginApi(private val client: HttpClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun push(url: GatewayUrl, profile: String?, formats: List<ReplyFormatSpec>): ReplyFormatsSync {
        val payload = ReplyFormats.pluginPayload(formats)
        val result = apiCall {
            client.put(url.resolve(ROUTE)) {
                profile?.takeIf { it.isNotBlank() }?.let { parameter("profile", it) }
                setBody(TextContent(payload, ContentType.Application.Json))
            }
        }
        return when {
            result is ApiResult.Success -> ReplyFormatsSync.Sent(formats.count { it.enabled }.coerceAtMost(ReplyFormats.MAX_FORMATS))
            result is ApiResult.Failed && (result.status == 404 || result.status == 405) -> ReplyFormatsSync.PluginMissing
            else -> ReplyFormatsSync.Failed(result)
        }
    }

    /** The ids the plugin holds for [profile], or null when it has no formats route. */
    suspend fun held(url: GatewayUrl, profile: String?): List<String>? {
        val result = apiCall {
            client.get(url.resolve(ROUTE)) { profile?.takeIf { it.isNotBlank() }?.let { parameter("profile", it) } }
        }
        if (result !is ApiResult.Success) return null
        val body = runCatching { json.parseToJsonElement(result.value.bodyAsText()) as? JsonObject }.getOrNull() ?: return null
        return (body["formats"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.get("id")?.toString()?.trim('"') }
    }

    companion object {
        const val ROUTE = "api/plugins/kyllene-reply-cards/formats"
    }
}
