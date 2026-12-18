package dev.hermeskotlin.core.plugins

import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.serialization.Serializable

/*
 * Living boards (upstream #697): the boards a board links to, its revision history and its Markdown, from GenUI's
 * released board routes (`blocks/{id}`, `/versions`, `/markdown`; v0.4.0), on the board's own gateway and profile.
 */

/** A board this one links to, by its address, with the plugin's note on why ("vs Q3"). */
@Serializable
data class GenUiBoardLink(val id: String, val note: String? = null)

/** One revision of a board; [current] is the one its address answers now. */
@Serializable
data class GenUiRevision(val version: Int, val current: Boolean = false)

@Serializable
private data class GenUiLinksResponse(val links: List<GenUiBoardLink>? = null)

@Serializable
private data class GenUiVersionsResponse(val versions: List<GenUiRevision>)

@Serializable
private data class GenUiMarkdownResponse(val markdown: String)

suspend fun GenUiApi.links(url: GatewayUrl, profile: String?, board: String): ApiResult<List<GenUiBoardLink>> =
    boardResource<GenUiLinksResponse>(url, profile, board, "").map { response ->
        response.links.orEmpty().filter { genUiBoardId.matches(it.id) && it.id != board }.distinctBy { it.id }
    }

/** The board's revisions, newest first; empty for a board never updated. */
suspend fun GenUiApi.versions(url: GatewayUrl, profile: String?, board: String): ApiResult<List<GenUiRevision>> =
    boardResource<GenUiVersionsResponse>(url, profile, board, "/versions").map { response ->
        response.versions.filter { it.version > 0 }.distinctBy { it.version }
    }

/** The board as GenUI's one text writer says it (what a chat that can't draw would show); [revision] null for the current one. */
suspend fun GenUiApi.markdown(url: GatewayUrl, profile: String?, board: String, revision: Int?): ApiResult<String> =
    boardResource<GenUiMarkdownResponse>(url, profile, board, "/markdown", revision).map { it.markdown }

private suspend inline fun <reified T> GenUiApi.boardResource(
    url: GatewayUrl,
    profile: String?,
    board: String,
    suffix: String,
    revision: Int? = null,
): ApiResult<T> {
    if (!genUiBoardId.matches(board) || (revision != null && revision < 1)) {
        return ApiResult.Failed(400, "Invalid GenUI board reference")
    }
    return apiCall {
        client.get(url.resolve("api/plugins/$GENUI_PLUGIN/blocks/$board$suffix")) {
            profile?.let { parameter("profile", it) }
            revision?.let { parameter("version", it) }
        }
    }.map { it.body<T>() }
}
