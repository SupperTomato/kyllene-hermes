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

/** A Hermes GenUI board's address: `secrets.token_hex(4)` in the plugin's store (`core/store.py` ID_PATTERN). */
internal const val GENUI_BOARD_ID_PATTERN = "[0-9a-f]{8}"

internal val genUiBoardId = Regex(GENUI_BOARD_ID_PATTERN)

/** What asking the gateway for a board's standalone page came to. */
sealed interface GenUiPage {
    data class Ready(val html: String) : GenUiPage
    data object Missing : GenUiPage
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
                    HttpStatusCode.NotFound -> return@execute GenUiPage.Missing
                    HttpStatusCode.Unauthorized -> return@execute GenUiPage.SignInRequired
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

const val GENUI_PLUGIN = "hermes-genui"

/** The standalone page carries its renderer, the escaped board data and saved state: the plugin's own limit. */
private const val GENUI_MAX_PAGE_BYTES = 4_000_000L
