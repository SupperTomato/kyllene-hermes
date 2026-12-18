package dev.hermeskotlin.core.botscreen

import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the `luna-screen` plugin can do on this gateway (`GET /health`). */
@Serializable
data class BotScreenPluginHealth(
    val status: String = "",
    /** `primary` when Copy can read the bot's selected text. */
    val copy: String = "",
    val version: Int = 0,
)

/** The text selected on the bot's screen (`POST /selection`). */
@Serializable
data class BotScreenSelection(
    val text: String = "",
)

/**
 * Copy from a bot's screen, through the `luna-screen` gateway plugin (a patch: server-patches/port4-screen4). The bot's
 * Xvnc runs with `-SendCutText=0`, so nothing the bot copies ever reaches a viewer over the stream; the plugin reads the
 * screen's selected text on the host instead, only for the viewer that holds the screen right now (its viewer id is
 * the capability, checked against the gateway's own lease before and after the read). Without the plugin both routes
 * answer 404 and the app says Copy needs it. After PR #321's protected selection read (MIT).
 */
class BotScreenCopyApi(client: HttpClient) : AdminRest(client) {

    suspend fun health(url: GatewayUrl): ApiResult<BotScreenPluginHealth> = getJson(url, path("health"), null)

    /** The text selected on [profile]'s screen (null: the launch profile), for the viewer [viewerId] that holds it. */
    suspend fun selection(url: GatewayUrl, profile: String?, viewerId: String): ApiResult<BotScreenSelection> =
        sendJson<JsonObject, BotScreenSelection>(url, Verb.Post, path("selection"), null, buildJsonObject {
            put("viewer_id", viewerId)
            if (!profile.isNullOrBlank()) put("profile", profile)
        })

    companion object {
        const val PLUGIN = "luna-screen"
        private fun path(route: String) = "api/plugins/$PLUGIN/$route"
    }
}
