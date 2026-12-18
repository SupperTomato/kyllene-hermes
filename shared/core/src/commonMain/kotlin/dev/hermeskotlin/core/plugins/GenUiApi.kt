package dev.hermeskotlin.core.plugins

import dev.hermeskotlin.core.gateway.*
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.http.contentType
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A Hermes GenUI board's address: `secrets.token_hex(4)` in the plugin's store (`core/store.py` ID_PATTERN). */
internal const val GENUI_BOARD_ID_PATTERN = "[0-9a-f]{8}"

internal val genUiBoardId = Regex(GENUI_BOARD_ID_PATTERN)

/** What asking the gateway for a board came to. */
sealed interface GenUiPage {
    /** The drawn board: GenUI's standalone page, for the widget sandbox. */
    data class Ready(val html: String) : GenUiPage
    /** The board as GenUI's own text writer says it, where the gateway's GenUI doesn't serve drawn pages. */
    data class Text(val markdown: String, val cut: Boolean = false) : GenUiPage
    data object Missing : GenUiPage
    /** The gateway's GenUI answered but can't send a drawn page (a release without `blocks/{id}/page`). */
    data object NotServed : GenUiPage
    /** No Hermes GenUI on this gateway, or it isn't allowed to serve its routes. */
    data object PluginMissing : GenUiPage
    data object SignInRequired : GenUiPage
    data object TimedOut : GenUiPage
    data object Failed : GenUiPage
}

/**
 * The Hermes GenUI plugin's routes (`/api/plugins/hermes-genui/...`), called with the owning gateway's
 * authenticated client and the reply's profile. The plugin is sagarmainkar/hermes-genui; its standalone board
 * page (`blocks/{id}/page`) is newer than its board JSON and dashboard routes.
 */
class GenUiApi(internal val client: HttpClient) {

    suspend fun page(url: GatewayUrl, profile: String?, boardId: String): GenUiPage {
        if (!genUiBoardId.matches(boardId)) return GenUiPage.Failed
        return try {
            client.prepareGet(url.resolve("api/plugins/$GENUI_PLUGIN/blocks/$boardId/page")) {
                profile?.let { parameter("profile", it) }
            }.execute { response ->
                when (response.status) {
                    // GenUI's own "not found" is a JSON {"error": ...}; a route no one serves is Hermes's {"detail": ...}.
                    HttpStatusCode.NotFound ->
                        return@execute if (response.isGenUiAnswer()) GenUiPage.Missing else GenUiPage.NotServed
                    HttpStatusCode.Unauthorized -> return@execute GenUiPage.SignInRequired
                    // A board GenUI can't draw as a page (an old snapshot), or no renderer on the gateway: say it as text.
                    HttpStatusCode.Conflict, HttpStatusCode.ServiceUnavailable, HttpStatusCode.MethodNotAllowed ->
                        return@execute GenUiPage.NotServed
                    HttpStatusCode.OK -> Unit
                    else -> return@execute GenUiPage.Failed
                }
                // A sign-in page or the dashboard's own HTML is never a board: only the plugin's marked page is.
                if (response.headers["X-Hermes-GenUI-Page"] != "1" ||
                    response.contentType()?.withoutParameters() != ContentType.Text.Html ||
                    (response.contentLength() ?: 0) > GENUI_MAX_PAGE_BYTES
                ) return@execute GenUiPage.Failed

                val bytes = response.bodyAsChannel().readBuffer(GENUI_MAX_PAGE_BYTES + 1).readByteArray()
                if (bytes.isEmpty() || bytes.size > GENUI_MAX_PAGE_BYTES) return@execute GenUiPage.Failed
                val html = bytes.decodeToString(throwOnInvalidSequence = true)
                if (html.isBlank()) GenUiPage.Failed else GenUiPage.Ready(html)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            GenUiPage.Failed
        }
    }
}

/**
 * The board as text where the drawn page isn't served (research note [173]: every GenUI release so far lacks the
 * page route): `blocks/{id}/markdown` (GenUI 0.4.0+), what a chat that can't draw would have said. Says whether the
 * board is gone, or GenUI itself is missing from the gateway.
 */
suspend fun GenUiApi.boardText(url: GatewayUrl, profile: String?, boardId: String): GenUiPage {
    if (!genUiBoardId.matches(boardId)) return GenUiPage.Failed
    return try {
        client.prepareGet(url.resolve("api/plugins/$GENUI_PLUGIN/blocks/$boardId/markdown")) {
            profile?.let { parameter("profile", it) }
        }.execute { response ->
            when (response.status) {
                HttpStatusCode.NotFound ->
                    return@execute if (response.isGenUiAnswer()) GenUiPage.Missing else GenUiPage.PluginMissing
                HttpStatusCode.Forbidden -> return@execute GenUiPage.PluginMissing
                HttpStatusCode.Unauthorized -> return@execute GenUiPage.SignInRequired
                HttpStatusCode.OK -> Unit
                else -> return@execute GenUiPage.Failed
            }
            if (response.contentType()?.withoutParameters() != ContentType.Application.Json) return@execute GenUiPage.Failed
            val bytes = response.bodyAsChannel().readBuffer(GENUI_MAX_TEXT_BYTES + 1).readByteArray()
            if (bytes.size > GENUI_MAX_TEXT_BYTES) return@execute GenUiPage.Failed
            val body = genUiJson.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
                ?: return@execute GenUiPage.Failed
            val markdown = (body["markdown"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                ?: return@execute GenUiPage.Failed
            if (markdown.isEmpty()) return@execute GenUiPage.Missing
            val cut = markdown.length > GENUI_MAX_TEXT_CHARS
            GenUiPage.Text(if (cut) markdown.take(GENUI_MAX_TEXT_CHARS).substringBeforeLast('\n') else markdown, cut)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        GenUiPage.Failed
    }
}

/** The board as the chat can show it: the drawn page when the gateway serves it, else GenUI's text of it. */
suspend fun GenUiApi.board(url: GatewayUrl, profile: String?, boardId: String): GenUiPage =
    when (val page = page(url, profile, boardId)) {
        GenUiPage.NotServed -> when (val text = boardText(url, profile, boardId)) {
            is GenUiPage.Text, GenUiPage.Missing, GenUiPage.PluginMissing, GenUiPage.SignInRequired -> text
            else -> GenUiPage.NotServed
        }
        else -> page
    }

/** Whether a 404 came from GenUI itself (`{"error": ...}`), rather than from a gateway with no such route. */
private suspend fun io.ktor.client.statement.HttpResponse.isGenUiAnswer(): Boolean = runCatching {
    val bytes = bodyAsChannel().readBuffer(4_096).readByteArray()
    (genUiJson.parseToJsonElement(bytes.decodeToString()) as? JsonObject)?.containsKey("error") == true
}.getOrDefault(false)

private val genUiJson = Json { ignoreUnknownKeys = true }

/** A board's text is a chat message's worth: its whole Markdown is a Copy away (GenUiBoardDetails.kt). */
private const val GENUI_MAX_TEXT_CHARS = 40_000
private const val GENUI_MAX_TEXT_BYTES = 1_000_000L

const val GENUI_PLUGIN = "hermes-genui"

/** The standalone page carries its renderer, the escaped board data and saved state: the plugin's own limit. */
private const val GENUI_MAX_PAGE_BYTES = 4_000_000L
