package dev.hermeskotlin.core.gitreview4

import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.network.errorMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the sheet stands before it can show the repo. */
sealed interface GitReviewPhase {
    data object Loading : GitReviewPhase
    /** The chat has no working folder to look in. */
    data object NoFolder : GitReviewPhase
    /** The gateway answered 404: this Hermes has no Git routes. */
    data object NoRoutes : GitReviewPhase
    /** The folder is not inside a Git repository. */
    data object NotRepo : GitReviewPhase
    data class Failed(val message: String) : GitReviewPhase
    data object Ready : GitReviewPhase
}

/** Where Push and Create PR would send the branch, as far as the gateway says. */
sealed interface GitPushTarget {
    /** The stock gateway doesn't say which remote: Push and Create PR need the port4-gitreview4 patch. */
    data object NeedsPatch : GitPushTarget
    /** A detached HEAD: the gateway's push does nothing there. */
    data object Detached : GitPushTarget
    /** The remote the push would use isn't set up in this repo, so the push would fail. */
    data class NoRemote(val remote: String) : GitPushTarget
    /** [branch] goes to [remote] at [url]; [upstream] is null when the push sets it (`push -u`). */
    data class Known(val remote: String, val url: String, val branch: String, val upstream: String?) : GitPushTarget
}

fun GitStatus.pushTarget(): GitPushTarget {
    if (!confirmedShip) return GitPushTarget.NeedsPatch
    val remotes = remotes ?: return GitPushTarget.NeedsPatch
    val branch = branch?.takeIf { !detached } ?: return GitPushTarget.Detached
    val remote = pushRemote ?: return GitPushTarget.Detached
    val url = remotes.firstOrNull { it.name == remote }?.url ?: return GitPushTarget.NoRemote(remote)
    return GitPushTarget.Known(remote, url, branch, upstream)
}

/** What Commit would take: the staged files, or (nothing staged) every changed file, which the gateway stages first. */
data class GitCommitPlan(
    val stagesEverything: Boolean,
    /** How many files go in (the gateway lists at most 200 by name). */
    val count: Int,
    val files: List<String>,
)

fun GitStatus.commitPlan(): GitCommitPlan =
    if (staged > 0) {
        GitCommitPlan(false, staged, files.filter { it.staged }.map { it.path })
    } else {
        GitCommitPlan(true, changed, files.map { it.path })
    }

/**
 * What Discard would lose. Tracked files go back to the last commit ([restored], [linesLost] lines of change gone);
 * untracked files are DELETED ([deleted]). Files added to the index but never committed ([kept]) stay: the gateway's
 * `checkout HEAD` doesn't know them and `clean` skips tracked files.
 */
data class GitDiscardPlan(
    val restored: List<GitReviewFile>,
    val deleted: List<GitReviewFile>,
    val kept: List<GitReviewFile>,
    val linesLost: Int,
) {
    val empty: Boolean get() = restored.isEmpty() && deleted.isEmpty()
}

/** [file] null: everything. */
fun discardPlan(files: List<GitReviewFile>, file: String? = null): GitDiscardPlan {
    val chosen = if (file == null) files else files.filter { it.path == file }
    val deleted = chosen.filter { it.isUntracked }
    val kept = chosen.filter { it.status == "A" }
    val restored = chosen.filter { !it.isUntracked && it.status != "A" }
    return GitDiscardPlan(restored, deleted, kept, (restored + deleted).sumOf { it.added + it.removed })
}

/** Something that changes the repo or reaches outside it; each runs only from a confirm dialog in the sheet. */
sealed interface GitAction {
    data class Stage(val file: String?) : GitAction
    data class Unstage(val file: String?) : GitAction
    data class Discard(val file: String?) : GitAction
    data class Commit(val message: String) : GitAction
    /** The gateway verifies the destination shown in the dialog before pushing. */
    data class Push(val target: GitPushTarget.Known) : GitAction
    data class CreatePullRequest(val target: GitPushTarget.Known) : GitAction
    data class SwitchBranch(val branch: String) : GitAction
    data class AddWorktree(val name: String?, val ignoreDiskSpace: Boolean = false) : GitAction
    data class RemoveWorktree(val path: String, val force: Boolean) : GitAction
}

/** How the last action ended well, for a line under the sheet. */
sealed interface GitNotice {
    data object Committed : GitNotice
    data class Pushed(val remote: String) : GitNotice
    data class PullRequestOpened(val url: String) : GitNotice
    data class Switched(val branch: String) : GitNotice
    data class WorktreeAdded(val path: String) : GitNotice
    data object WorktreeRemoved : GitNotice
}

/** A diff being read: null text while it loads, [error] when it failed. */
data class GitDiffLoad(val text: String? = null, val error: String? = null)

data class GitReviewState(
    val phase: GitReviewPhase = GitReviewPhase.Loading,
    val folder: String? = null,
    val status: GitStatus? = null,
    /** Null until the list arrives. */
    val files: List<GitReviewFile>? = null,
    /** By [GitReviewModel.diffKey]. */
    val diffs: Map<String, GitDiffLoad> = emptyMap(),
    val ship: GitShipInfo? = null,
    val branches: List<GitBranch>? = null,
    val worktrees: List<GitWorktree>? = null,
    /** The action running now; the sheet's buttons wait for it. */
    val busy: GitAction? = null,
    /** Why the last action or read failed: git's own words where the gateway passes them on. */
    val error: String? = null,
    val notice: GitNotice? = null,
    /** A worktree the gateway refused for low disk space: the sheet offers to create it anyway. */
    val lowDiskWorktree: GitAction.AddWorktree? = null,
    /** A worktree git wouldn't remove (changes in it): the sheet offers to remove it anyway, losing them. */
    val refusedRemoval: GitAction.RemoveWorktree? = null,
) {
    val pushTarget: GitPushTarget? get() = status?.pushTarget()
}

/**
 * The Git review sheet's state for one gateway and working folder. Reads run as the sheet asks; [run] performs an
 * action the user confirmed, then reads the repo again.
 */
class GitReviewModel(private val api: GitReviewApi, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(GitReviewState())
    val state: StateFlow<GitReviewState> = _state.asStateFlow()

    private var gateway: GatewayUrl? = null
    private var folder: String? = null
    private var loading: Job? = null
    private var root: String? = null
    private var operation: Job? = null
    private var targetVersion = 0

    /** Bumped on every (re)load and action, so a read started before is dropped. */
    private var version = 0

    private val jobs = mutableListOf<Job>()

    /** Nothing is being read or done right now. */
    val idle: Boolean get() = jobs.all { it.isCompleted }

    private fun launch(block: suspend CoroutineScope.() -> Unit): Job {
        jobs.removeAll { it.isCompleted }
        return scope.launch(block = block).also { jobs += it }
    }

    /** Opens the sheet on [folder] (blank or null: the chat has none). */
    fun open(gateway: GatewayUrl, folder: String?) {
        if (this.gateway == gateway && this.folder == folder && operation?.isActive == true) return
        loading?.cancel()
        version++
        targetVersion++
        root = null
        this.gateway = gateway
        this.folder = folder?.takeIf { it.isNotBlank() }
        _state.value = GitReviewState(folder = this.folder)
        refresh()
    }

    /** Reads the status and the changed files again, keeping the tabs already read until they are read again. */
    fun refresh(keepNotice: Boolean = false) {
        if (current().busy != null) return
        val url = gateway ?: return
        val path = folder ?: return _state.update { it.copy(phase = GitReviewPhase.NoFolder) }
        loading?.cancel()
        val asked = ++version
        _state.update { it.copy(phase = GitReviewPhase.Loading, error = if (keepNotice) it.error else null) }
        loading = launch {
            when (val status = api.status(url, path)) {
                is ApiResult.Success -> {
                    val value = status.value
                    if (value == null) return@launch apply(asked) { it.copy(phase = GitReviewPhase.NotRepo, status = null) }
                    val trees = api.worktrees(url, path)
                    val worktrees = (trees as? ApiResult.Success)?.value?.worktrees
                    // Porcelain paths are relative to the worktree root, even when the chat uses a subfolder.
                    val worktree = worktrees.orEmpty().filter { tree ->
                        val base = tree.path.trimEnd('/', '\\')
                        path == tree.path || path.startsWith("$base/") || path.startsWith("$base\\")
                    }.maxByOrNull { it.path.length }
                    val repoPath = worktree?.path ?: path
                    val files = api.changes(url, repoPath)
                    if (asked != version) return@launch
                    root = worktree?.path
                    apply(asked) {
                        it.copy(
                            phase = GitReviewPhase.Ready, status = value, diffs = emptyMap(), worktrees = worktrees,
                            files = (files as? ApiResult.Success)?.value?.files,
                            error = it.error ?: files.errorMessage ?: trees.errorMessage,
                            notice = if (keepNotice) it.notice else null,
                        )
                    }
                    if (current().branches != null) readBranches(url, repoPath, asked)
                    if (value.pushTarget() is GitPushTarget.Known) {
                        (api.shipInfo(url, repoPath) as? ApiResult.Success)?.value?.let { ship -> apply(asked) { s -> s.copy(ship = ship) } }
                    }
                }
                is ApiResult.Failed -> apply(asked) {
                    it.copy(phase = if (status.status == 404) GitReviewPhase.NoRoutes else GitReviewPhase.Failed(status.message))
                }
                else -> apply(asked) { it.copy(phase = GitReviewPhase.Failed(status.errorMessage.orEmpty())) }
            }
        }
    }

    private fun current() = _state.value

    /** The Branches tab opened. */
    fun loadBranches() {
        val url = gateway ?: return
        val path = root ?: folder ?: return
        val asked = version
        launch { readBranches(url, path, asked) }
    }

    /** The Worktrees tab opened. */
    fun loadWorktrees() {
        val url = gateway ?: return
        val path = root ?: folder ?: return
        val asked = version
        launch { readWorktrees(url, path, asked) }
    }

    private suspend fun readBranches(url: GatewayUrl, path: String, asked: Int) {
        when (val read = api.branches(url, path)) {
            is ApiResult.Success -> apply(asked) { it.copy(branches = read.value.branches) }
            else -> apply(asked) { it.copy(branches = it.branches ?: emptyList(), error = read.errorMessage) }
        }
    }

    private suspend fun readWorktrees(url: GatewayUrl, path: String, asked: Int) {
        when (val read = api.worktrees(url, path)) {
            is ApiResult.Success -> apply(asked) { it.copy(worktrees = read.value.worktrees) }
            else -> apply(asked) { it.copy(worktrees = it.worktrees ?: emptyList(), error = read.errorMessage) }
        }
    }

    /** Reads [file]'s diff once (the staged part when [staged]); a failed read is tried again on the next call. */
    fun loadDiff(file: String, staged: Boolean) {
        val url = gateway ?: return
        val path = root ?: folder ?: return
        val key = diffKey(file, staged)
        val known = _state.value.diffs[key]
        if (known != null && known.error == null) return
        _state.update { it.copy(diffs = it.diffs + (key to GitDiffLoad())) }
        val asked = version
        launch {
            val load = when (val read = api.diff(url, path, file, staged)) {
                is ApiResult.Success -> GitDiffLoad(text = read.value.diff)
                else -> GitDiffLoad(error = read.errorMessage.orEmpty())
            }
            apply(asked) { it.copy(diffs = it.diffs + (key to load)) }
        }
    }

    /** Performs [action], which the user has just confirmed; one at a time. */
    fun run(action: GitAction) {
        val url = gateway ?: return
        val path = root ?: folder ?: return
        val state = current()
        if (state.phase != GitReviewPhase.Ready || state.busy != null || operation?.isActive == true) return
        val target = when (action) {
            is GitAction.Push -> action.target
            is GitAction.CreatePullRequest -> action.target
            else -> null
        }
        if (target != null && state.pushTarget != target) return
        val asked = targetVersion
        version++
        _state.update { it.copy(busy = action, error = null, notice = null, lowDiskWorktree = null, refusedRemoval = null) }
        operation = launch {
            var notice: GitNotice? = null
            val result: ApiResult<*> = when (action) {
                is GitAction.Stage -> api.stage(url, path, action.file)
                is GitAction.Unstage -> api.unstage(url, path, action.file)
                is GitAction.Discard -> api.discard(url, path, action.file)
                is GitAction.Commit -> api.commit(url, path, action.message).also { notice = GitNotice.Committed }
                is GitAction.Push -> api.push(url, path, action.target).also { notice = GitNotice.Pushed(action.target.remote) }
                is GitAction.CreatePullRequest -> api.createPullRequest(url, path, action.target).also {
                    if (it is ApiResult.Success) notice = GitNotice.PullRequestOpened(it.value.url)
                }
                is GitAction.SwitchBranch -> api.switchBranch(url, path, action.branch).also { notice = GitNotice.Switched(action.branch) }
                is GitAction.AddWorktree -> api.addWorktree(url, path, action.name, action.ignoreDiskSpace).also {
                    if (it is ApiResult.Success) notice = GitNotice.WorktreeAdded(it.value.path)
                }
                is GitAction.RemoveWorktree -> api.removeWorktree(url, path, action.path, action.force).also { notice = GitNotice.WorktreeRemoved }
            }
            if (asked != targetVersion) return@launch
            val lowDisk = action is GitAction.AddWorktree && !action.ignoreDiskSpace &&
                result is ApiResult.Unavailable && (result.failure as? GatewayFailure.ServerError)?.status == 507
            _state.update {
                when {
                    result is ApiResult.Success -> it.copy(busy = null, notice = notice)
                    lowDisk -> it.copy(busy = null, lowDiskWorktree = action as GitAction.AddWorktree)
                    action is GitAction.RemoveWorktree && !action.force && result is ApiResult.Failed && result.status == 400 && "--force" in result.message ->
                        it.copy(busy = null, error = result.message, refusedRemoval = action)
                    else -> it.copy(busy = null, error = result.errorMessage)
                }
            }
            refresh(keepNotice = true)
        }
    }

    /** The low-disk question was answered no, or a message read. */
    fun dismissMessages() {
        _state.update { it.copy(error = null, notice = null, lowDiskWorktree = null, refusedRemoval = null) }
    }

    private fun apply(asked: Int, change: (GitReviewState) -> GitReviewState) {
        if (asked == version) _state.update(change)
    }

    companion object {
        fun diffKey(file: String, staged: Boolean): String = (if (staged) "s:" else "w:") + file
    }
}
