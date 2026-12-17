package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** A coding chat's pull request as the card shows it. [checks] only with the kyllene-reply-cards plugin. */
data class ChatPullRequest(
    val number: Int,
    val title: String,
    /** open, closed, merged or draft. */
    val state: String,
    val url: String,
    val repo: String,
    val headRef: String,
    val baseRef: String,
    val additions: Int?,
    val deletions: Int?,
    val changedFiles: Int?,
    val checks: Checks?,
    val mergeable: String?,
    val reviewDecision: String?,
) {
    data class Checks(val passed: Int, val failed: Int, val pending: Int, val skipped: Int, val failing: List<String>) {
        val total: Int get() = passed + failed + pending + skipped
    }

    val open: Boolean get() = state == "open" || state == "draft"
}

/** What the gateway could say about a chat's folder. */
sealed interface PullRequestStatus {
    /** The branch has a pull request; [others] are the author's other open ones (plugin only). */
    data class Found(val pr: ChatPullRequest, val branch: String?, val withPlugin: Boolean, val others: List<ChatPullRequest>) : PullRequestStatus

    /** gh works but the branch has none. */
    data class NoPullRequest(val branch: String?) : PullRequestStatus

    /** The folder isn't a git repository. */
    data object NotARepository : PullRequestStatus

    /** gh is missing or not signed in on the gateway. */
    data object GitHubNotReady : PullRequestStatus

    /** The gateway has neither the plugin nor its git routes. */
    data object Unsupported : PullRequestStatus

    data class Failed(val result: ApiResult<*>) : PullRequestStatus
}

/**
 * Reads a chat's pull request through the gateway, only when asked (the card asks while its chat is on screen):
 * the kyllene-reply-cards plugin's `/pr` (state, branch, CI checks) when it's there, else the gateway's own git
 * routes (`/api/git/review/ship-info`, `/api/git/status`, `/api/git/github-pr`: state, branch and size, no checks).
 * Read-only: nothing here changes the repository or the pull request.
 */
class ReplyCardsPrApi(private val client: HttpClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun status(url: GatewayUrl, folder: String): PullRequestStatus {
        val plugin = get(url, PLUGIN_PR, folder)
        when {
            plugin is ApiResult.Success -> return fromPlugin(url, folder, plugin.value)
            plugin is ApiResult.Failed && plugin.status == 400 -> return PullRequestStatus.NotARepository
            plugin is ApiResult.Failed && (plugin.status == 404 || plugin.status == 405) -> Unit
            else -> return PullRequestStatus.Failed(plugin)
        }
        return stock(url, folder)
    }

    private suspend fun get(url: GatewayUrl, route: String, folder: String, extra: Map<String, String> = emptyMap()): ApiResult<JsonObject> {
        val got = apiCall {
            client.get(url.resolve(route)) {
                if (folder.isNotEmpty()) parameter("path", folder)
                extra.forEach { (k, v) -> parameter(k, v) }
            }
        }
        return when (got) {
            is ApiResult.Success -> runCatching { json.parseToJsonElement(got.value.bodyAsText()) as? JsonObject }.getOrNull()
                ?.let { ApiResult.Success(it) } ?: ApiResult.Failed(0, "not JSON")
            is ApiResult.Failed -> got
            is ApiResult.Unavailable -> got
            ApiResult.InvalidCredentials -> ApiResult.InvalidCredentials
            ApiResult.SessionExpired -> ApiResult.SessionExpired
            ApiResult.RateLimited -> ApiResult.RateLimited
        }
    }

    private suspend fun fromPlugin(url: GatewayUrl, folder: String, body: JsonObject): PullRequestStatus {
        val branch = body.str("branch")
        if ((body["ghReady"] as? JsonPrimitive)?.booleanOrNull == false) return PullRequestStatus.GitHubNotReady
        val pr = (body["pr"] as? JsonObject)?.let { parsePlugin(it) } ?: return PullRequestStatus.NoPullRequest(branch)
        val others = (get(url, PLUGIN_PRS, folder) as? ApiResult.Success)?.value?.let { o ->
            (o["prs"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::parsePlugin) }
        }.orEmpty().filter { it.number != pr.number }
        return PullRequestStatus.Found(pr, branch, withPlugin = true, others = others)
    }

    private suspend fun stock(url: GatewayUrl, folder: String): PullRequestStatus {
        val ship = get(url, SHIP_INFO, folder)
        if (ship is ApiResult.Failed && (ship.status == 404 || ship.status == 405)) return PullRequestStatus.Unsupported
        if (ship !is ApiResult.Success) return PullRequestStatus.Failed(ship)
        if ((ship.value["ghReady"] as? JsonPrimitive)?.booleanOrNull != true) return PullRequestStatus.GitHubNotReady
        val branch = (get(url, GIT_STATUS, folder) as? ApiResult.Success)?.value?.str("branch")
        val pr = ship.value["pr"] as? JsonObject ?: return PullRequestStatus.NoPullRequest(branch)
        val prUrl = pr.str("url") ?: return PullRequestStatus.NoPullRequest(branch)
        val number = (pr["number"] as? JsonPrimitive)?.intOrNull ?: return PullRequestStatus.NoPullRequest(branch)
        val (owner, repo) = ownerRepo(prUrl) ?: ("" to "")
        val detail = if (owner.isNotEmpty()) (get(url, GITHUB_PR, "", mapOf("owner" to owner, "repo" to repo, "number" to number.toString())) as? ApiResult.Success)?.value else null
        val state = detail?.str("state") ?: pr.str("state")?.lowercase() ?: "open"
        return PullRequestStatus.Found(
            ChatPullRequest(
                number = number,
                title = detail?.str("title").orEmpty(),
                state = state,
                url = prUrl,
                repo = if (owner.isNotEmpty()) "$owner/$repo" else "",
                headRef = detail?.str("headRef") ?: branch.orEmpty(),
                baseRef = detail?.str("baseRef").orEmpty(),
                additions = detail?.int("additions"),
                deletions = detail?.int("deletions"),
                changedFiles = detail?.int("changedFiles"),
                checks = null,
                mergeable = null,
                reviewDecision = null,
            ),
            branch, withPlugin = false, others = emptyList(),
        )
    }

    private fun parsePlugin(o: JsonObject): ChatPullRequest? {
        val number = (o["number"] as? JsonPrimitive)?.intOrNull ?: return null
        val prUrl = o.str("url").orEmpty()
        val checks = (o["checks"] as? JsonObject)?.let { c ->
            ChatPullRequest.Checks(c.int("passed") ?: 0, c.int("failed") ?: 0, c.int("pending") ?: 0, c.int("skipped") ?: 0,
                (c["failing"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty())
        }
        val draft = (o["draft"] as? JsonPrimitive)?.booleanOrNull == true
        val state = o.str("state")?.lowercase() ?: "open"
        return ChatPullRequest(
            number, o.str("title").orEmpty(), if (draft && state == "open") "draft" else state, prUrl,
            ownerRepo(prUrl)?.let { "${it.first}/${it.second}" }.orEmpty(),
            o.str("headRef").orEmpty(), o.str("baseRef").orEmpty(), o.int("additions"), o.int("deletions"), o.int("changedFiles"),
            checks, o.str("mergeable"), o.str("reviewDecision"),
        )
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() && it != "null" }

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    companion object {
        const val PLUGIN_PR = "api/plugins/kyllene-reply-cards/pr"
        const val PLUGIN_PRS = "api/plugins/kyllene-reply-cards/prs"
        const val SHIP_INFO = "api/git/review/ship-info"
        const val GIT_STATUS = "api/git/status"
        const val GITHUB_PR = "api/git/github-pr"

        /** `https://github.com/owner/repo/pull/12` → owner, repo. */
        fun ownerRepo(prUrl: String): Pair<String, String>? {
            val parts = prUrl.substringAfter("://").split('/')
            if (parts.size < 5 || parts[3] != "pull") return null
            return parts[1] to parts[2]
        }
    }
}
