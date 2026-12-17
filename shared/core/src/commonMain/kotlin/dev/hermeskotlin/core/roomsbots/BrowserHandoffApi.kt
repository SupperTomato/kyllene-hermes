package dev.hermeskotlin.core.roomsbots

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One open browser handoff: a bot asked the user to do a step only a person can (sign in, 2FA, a captcha). */
data class BrowserHandoff(val id: String, val reason: String, val taskId: String? = null)

/**
 * The agent-requested browser sign-in handoff (`browser_handoff`), served by the hermes-mobile gateway plugin
 * (`/api/plugins/hermes-mobile/`, server-patches/port3-rooms-bots): the tool opens a handoff and waits; the app
 * shows it in the chat and says Done (or Cancel), and the tool returns so the bot carries on. A gateway without the
 * plugin answers 404 and the app shows nothing.
 */
class BrowserHandoffApi(private val client: HttpClient) {

    /** The open handoffs of the chat known by [sessionIds] (its stored and live ids). */
    suspend fun open(url: GatewayUrl, sessionIds: List<String>): ApiResult<List<BrowserHandoff>> =
        apiCall {
            client.get(url.resolve("$ROOT/browser")) {
                sessionIds.filter { it.isNotBlank() }.forEach { parameter("session", it) }
                // Keeps the bot's browser open while the card is on screen.
                parameter("hold", 1)
            }
        }.map { parseBrowserHandoffs(it.bodyAsText()) }

    /** Ends handoff [id]: [done] when the user finished, otherwise cancelled. */
    suspend fun finish(url: GatewayUrl, id: String, done: Boolean): ApiResult<Unit> =
        apiCall {
            client.post(url.resolve("$ROOT/handoffs/${id.encodeURLPathPart()}")) {
                contentType(ContentType.Application.Json)
                setBody("""{"status":"${if (done) "done" else "cancelled"}"}""")
            }
        }.map { }

    companion object {
        const val ROOT = "api/plugins/hermes-mobile"

        /** The tool a bot calls to hand its browser over. */
        const val TOOL = "browser_handoff"
    }
}

/** `GET /browser`'s handoffs; anything unreadable is none. */
fun parseBrowserHandoffs(body: String): List<BrowserHandoff> {
    val root = runCatching { HermesJson.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return emptyList()
    return (root["handoffs"] as? JsonArray).orEmpty().mapNotNull { row ->
        val obj = row as? JsonObject ?: return@mapNotNull null
        fun text(key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val id = text("id") ?: return@mapNotNull null
        BrowserHandoff(id, text("reason").orEmpty(), text("task_id"))
    }
}
