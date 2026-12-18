package dev.hermeskotlin.core.gitreview4

import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import kotlinx.serialization.Serializable
import org.koin.dsl.module

/** One changed file in `GET /api/git/status`. */
@Serializable
data class GitStatusFile(
    val path: String = "",
    val staged: Boolean = false,
    val unstaged: Boolean = false,
    val untracked: Boolean = false,
    val conflicted: Boolean = false,
)

/** A remote's name and push URL, credentials already stripped by the gateway (port4-gitreview4 patch). */
@Serializable
data class GitRemote(val name: String = "", val url: String = "")

/**
 * `GET /api/git/status` (hermes_cli/web_git.py `repo_status`): the branch and its changed files. [remotes],
 * [upstream] and [pushRemote] come only from a gateway with the port4-gitreview4 patch: [remotes] is null without it.
 */
@Serializable
data class GitStatus(
    val branch: String? = null,
    val defaultBranch: String? = null,
    val detached: Boolean = false,
    val ahead: Int = 0,
    val behind: Int = 0,
    val staged: Int = 0,
    val unstaged: Int = 0,
    val untracked: Int = 0,
    val conflicted: Int = 0,
    val changed: Int = 0,
    val added: Int = 0,
    val removed: Int = 0,
    val files: List<GitStatusFile> = emptyList(),
    val upstream: String? = null,
    val pushRemote: String? = null,
    val confirmedShip: Boolean = false,
    val remotes: List<GitRemote>? = null,
)

/** A row of `GET /api/git/review/list`: [status] is git's letter (M, A, D, R, ? untracked, U conflicted). */
@Serializable
data class GitReviewFile(
    val path: String = "",
    val added: Int = 0,
    val removed: Int = 0,
    val status: String = "M",
    val staged: Boolean = false,
) {
    val isUntracked: Boolean get() = status == "?"
}

@Serializable
data class GitReviewList(val files: List<GitReviewFile> = emptyList(), val base: String? = null)

@Serializable
data class GitDiffText(val diff: String = "")

@Serializable
data class GitPullRequest(val url: String = "", val state: String? = null, val number: Int? = null)

/** `GET /api/git/review/ship-info`: whether `gh` can open a pull request, and this branch's open one. */
@Serializable
data class GitShipInfo(val ghReady: Boolean = false, val pr: GitPullRequest? = null)

@Serializable
data class GitBranch(
    val name: String = "",
    val checkedOut: Boolean = false,
    val isDefault: Boolean = false,
    val isRemote: Boolean = false,
    val worktreePath: String? = null,
)

@Serializable
data class GitBranches(val branches: List<GitBranch> = emptyList())

@Serializable
data class GitWorktree(
    val path: String = "",
    val branch: String? = null,
    val isMain: Boolean = false,
    val detached: Boolean = false,
    val locked: Boolean = false,
)

@Serializable
data class GitWorktrees(val worktrees: List<GitWorktree> = emptyList())

@Serializable
data class GitWorktreeAdded(val path: String = "", val branch: String? = null)

@Serializable
data class GitCreatedPr(val url: String = "")

@Serializable
internal data class GitShipBody(val path: String, val remote: String, val url: String, val branch: String)

@Serializable
internal data class GitFileBody(val path: String, val file: String? = null)

@Serializable
internal data class GitCommitBody(val path: String, val message: String, val push: Boolean = false)

@Serializable
internal data class GitBranchSwitchBody(val path: String, val branch: String)

@Serializable
internal data class GitWorktreeAddBody(val path: String, val name: String? = null, val ignoreDiskSpace: Boolean = false)

@Serializable
internal data class GitWorktreeRemoveBody(val path: String, val worktreePath: String, val force: Boolean = false)

/**
 * The gateway's Git routes (hermes_cli/web_routers/git.py) for one working folder ([folder] is the `path` every
 * route takes). Reading is free; every call that changes the repo is made only after the user confirms it in the
 * sheet. A 404 on [status] means this Hermes has no Git routes. The routes take no profile.
 */
class GitReviewApi(client: HttpClient) : AdminRest(client) {

    /** Null: the folder is not in a Git repository. */
    suspend fun status(url: GatewayUrl, folder: String): ApiResult<GitStatus?> =
        getJson(url, "api/git/status", null) { parameter("path", folder) }

    suspend fun changes(url: GatewayUrl, folder: String): ApiResult<GitReviewList> =
        getJson(url, "api/git/review/list", null) {
            parameter("path", folder)
            parameter("scope", "uncommitted")
        }

    /** The file's diff: the staged part when [staged], else the working tree's (an untracked file reads as all added). */
    suspend fun diff(url: GatewayUrl, folder: String, file: String, staged: Boolean): ApiResult<GitDiffText> =
        getJson(url, "api/git/review/diff", null) {
            parameter("path", folder)
            parameter("file", file)
            parameter("scope", "uncommitted")
            if (staged) parameter("staged", true)
        }

    suspend fun shipInfo(url: GatewayUrl, folder: String): ApiResult<GitShipInfo> =
        getJson(url, "api/git/review/ship-info", null) { parameter("path", folder) }

    suspend fun branches(url: GatewayUrl, folder: String): ApiResult<GitBranches> =
        getJson(url, "api/git/branches", null) { parameter("path", folder) }

    suspend fun worktrees(url: GatewayUrl, folder: String): ApiResult<GitWorktrees> =
        getJson(url, "api/git/worktrees", null) { parameter("path", folder) }

    /** `git add` of [file], or of everything (`add -A`) when null. */
    suspend fun stage(url: GatewayUrl, folder: String, file: String?): ApiResult<Unit> =
        sendJson(url, Verb.Post, "api/git/review/stage", null, GitFileBody(folder, file?.let { ":(literal)$it" }))

    suspend fun unstage(url: GatewayUrl, folder: String, file: String?): ApiResult<Unit> =
        sendJson(url, Verb.Post, "api/git/review/unstage", null, GitFileBody(folder, file?.let { ":(literal)$it" }))

    /** Back to the last commit: tracked changes restored and untracked files DELETED (`checkout HEAD` + `clean -fd`). */
    suspend fun discard(url: GatewayUrl, folder: String, file: String?): ApiResult<Unit> =
        sendJson(url, Verb.Post, "api/git/review/revert", null, GitFileBody(folder, file?.let { ":(literal)$it" }))

    /** Commits what is staged; with nothing staged the gateway stages every change first (`add -A`). Never pushes. */
    suspend fun commit(url: GatewayUrl, folder: String, message: String): ApiResult<Unit> =
        sendJson(url, Verb.Post, "api/git/review/commit", null, GitCommitBody(folder, message, push = false)) { slow() }

    suspend fun push(url: GatewayUrl, folder: String, target: GitPushTarget.Known): ApiResult<Unit> =
        sendJson(url, Verb.Post, "api/git/review/push", null, GitShipBody(folder, target.remote, target.url, target.branch)) { slow() }

    /** Pushes the branch, then `gh pr create --fill`. */
    suspend fun createPullRequest(url: GatewayUrl, folder: String, target: GitPushTarget.Known): ApiResult<GitCreatedPr> =
        sendJson(url, Verb.Post, "api/git/review/create-pr", null, GitShipBody(folder, target.remote, target.url, target.branch)) { slow() }

    suspend fun switchBranch(url: GatewayUrl, folder: String, branch: String): ApiResult<Unit> =
        sendJson(url, Verb.Post, "api/git/branch/switch", null, GitBranchSwitchBody(folder, branch))

    /** A new worktree in `.worktrees/<name>` on a new branch from HEAD. A 507 means the disk is low ([ignoreDiskSpace] goes ahead). */
    suspend fun addWorktree(url: GatewayUrl, folder: String, name: String?, ignoreDiskSpace: Boolean): ApiResult<GitWorktreeAdded> =
        sendJson(url, Verb.Post, "api/git/worktree/add", null, GitWorktreeAddBody(folder, name?.trim()?.ifEmpty { null }, ignoreDiskSpace)) { slow() }

    suspend fun removeWorktree(url: GatewayUrl, folder: String, worktreePath: String, force: Boolean): ApiResult<Unit> =
        sendJson(url, Verb.Post, "api/git/worktree/remove", null, GitWorktreeRemoveBody(folder, worktreePath, force))
}

/** Round 4's Git review: its gateway client; the sheet reads it through Koin. */
val gitReview4CoreModule = module {
    single { GitReviewApi(get()) }
}
