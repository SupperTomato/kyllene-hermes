package dev.hermeskotlin.ui.gitreview4

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.FolderGit2
import com.composables.icons.lucide.FolderX
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.GitPullRequest
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.CheckpointDiff
import dev.hermeskotlin.core.gitreview4.GitAction
import dev.hermeskotlin.core.gitreview4.GitBranch as GitBranchInfo
import dev.hermeskotlin.core.gitreview4.GitDiffLoad
import dev.hermeskotlin.core.gitreview4.GitNotice
import dev.hermeskotlin.core.gitreview4.GitPushTarget
import dev.hermeskotlin.core.gitreview4.GitReviewFile
import dev.hermeskotlin.core.gitreview4.GitReviewModel
import dev.hermeskotlin.core.gitreview4.GitReviewPhase
import dev.hermeskotlin.core.gitreview4.GitReviewState
import dev.hermeskotlin.core.gitreview4.GitStatus
import dev.hermeskotlin.core.gitreview4.GitWorktree
import dev.hermeskotlin.core.gitreview4.commitPlan
import dev.hermeskotlin.core.gitreview4.discardPlan
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.CopyableOnDesktop
import dev.hermeskotlin.ui.chat.DiffText
import dev.hermeskotlin.ui.chat.LunaChatSheet
import dev.hermeskotlin.ui.chat.LunaSheetCardEdge
import dev.hermeskotlin.ui.chat.LunaSheetDivider
import dev.hermeskotlin.ui.chat.LunaSheetEmpty
import dev.hermeskotlin.ui.chat.LunaSheetGroup
import dev.hermeskotlin.ui.chat.LunaSheetRow
import dev.hermeskotlin.ui.chat.LunaSheetSkeleton
import dev.hermeskotlin.ui.chat.LunaSheetTitle
import dev.hermeskotlin.ui.chat.Well
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The sheet's three tabs. */
internal enum class GitReviewTab { Changes, Branches, Worktrees }

/** A confirm dialog the sheet shows before an action; the action runs only from its confirm button. */
internal sealed interface GitAsk {
    data class Stage(val file: String?) : GitAsk
    data class Unstage(val file: String?) : GitAsk
    data class Discard(val file: String?) : GitAsk
    data object Commit : GitAsk
    data class Push(val target: GitPushTarget.Known) : GitAsk
    data class PullRequest(val target: GitPushTarget.Known) : GitAsk
    data class Switch(val branch: String) : GitAsk
    data object AddWorktree : GitAsk
    data class RemoveWorktree(val path: String) : GitAsk
}

/** How many file names a dialog lists before "+N more". */
private const val LISTED_FILES = 3

/** The Git review sheet, driven by [model]. */
@Composable
internal fun GitReviewSheet(visible: Boolean, model: GitReviewModel, onOpenUrl: (String) -> Unit, onDismiss: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    GitReviewSheetView(
        visible = visible,
        state = state,
        onAction = model::run,
        onDiff = model::loadDiff,
        onTab = { tab ->
            if (tab == GitReviewTab.Branches) model.loadBranches()
            if (tab == GitReviewTab.Worktrees) model.loadWorktrees()
        },
        onRefresh = { model.refresh() },
        onDismissMessages = model::dismissMessages,
        onOpenUrl = onOpenUrl,
        onDismiss = onDismiss,
    )
}

/** The sheet's layout apart from its model, so snapshots draw it from invented data. */
@Composable
internal fun GitReviewSheetView(
    visible: Boolean,
    state: GitReviewState,
    onAction: (GitAction) -> Unit,
    onDiff: (String, Boolean) -> Unit,
    onTab: (GitReviewTab) -> Unit,
    onRefresh: () -> Unit,
    onDismissMessages: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
    initialTab: GitReviewTab = GitReviewTab.Changes,
    initiallyExpanded: String? = null,
    initialAsk: GitAsk? = null,
) {
    var tab by remember { mutableStateOf(initialTab) }
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    var ask by remember { mutableStateOf(initialAsk) }
    val status = state.status
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val compact = windowHeight < 520.dp
    LunaChatSheet(visible = visible, onDismiss = onDismiss) {
        LunaSheetTitle(
            stringResource(Res.string.port4_gitreview4_title),
            subtitle = state.folder,
            leading = { TintedIcon(Lucide.GitBranch, Theme[colors][tintLilac], size = TintedIconSize.Medium) },
            trailing = if (state.phase == GitReviewPhase.Ready) {
                {
                    IconButton(Lucide.RefreshCw, stringResource(Res.string.port4_gitreview4_refresh), onRefresh, enabled = state.busy == null)
                }
            } else {
                null
            },
        )
        when (val phase = state.phase) {
            GitReviewPhase.Loading -> LunaSheetSkeleton(rows = 3, modifier = Modifier.padding(bottom = 8.dp))
            GitReviewPhase.NoFolder -> LunaSheetEmpty(
                Lucide.FolderX,
                stringResource(Res.string.port4_gitreview4_no_folder),
                body = stringResource(Res.string.port4_gitreview4_no_folder_body),
                tint = Theme[colors][tintSilver],
            )
            GitReviewPhase.NoRoutes -> LunaSheetEmpty(
                Lucide.CloudOff,
                stringResource(Res.string.port4_gitreview4_no_routes),
                body = stringResource(Res.string.port4_gitreview4_no_routes_body),
                tint = Theme[colors][tintSilver],
            )
            GitReviewPhase.NotRepo -> LunaSheetEmpty(
                Lucide.FolderGit2,
                stringResource(Res.string.port4_gitreview4_not_repo),
                body = stringResource(Res.string.port4_gitreview4_not_repo_body, state.folder.orEmpty()),
                tint = Theme[colors][tintSilver],
            )
            is GitReviewPhase.Failed -> LunaSheetEmpty(
                Lucide.CloudOff,
                stringResource(Res.string.port4_gitreview4_failed),
                body = phase.message.ifBlank { null },
                error = true,
            )
            GitReviewPhase.Ready -> if (status != null) {
                // A tall screen keeps the tabs and the commit and push buttons in place while the rest scrolls; the
                // cover screen scrolls everything under the title.
                val scrollMax = if (compact) (windowHeight - 110.dp).coerceAtLeast(160.dp) else (windowHeight - 380.dp).coerceIn(200.dp, 560.dp)
                val labels = GitReviewTab.entries.associateWith { gitReviewTabLabel(it) }
                val tabs: @Composable () -> Unit = {
                    SegmentedControl(
                        options = GitReviewTab.entries,
                        selected = tab,
                        onSelect = { tab = it; onTab(it) },
                        optionLabel = { labels.getValue(it) },
                        optionBadge = { if (it == GitReviewTab.Changes && status.changed > 0) status.changed.toString() else null },
                        modifier = Modifier.padding(horizontal = if (compact) 0.dp else LunaSheetCardEdge, vertical = 6.dp),
                    )
                }
                if (!compact) tabs()
                Column(
                    Modifier.fillMaxWidth().heightIn(max = scrollMax).verticalScrollWithBar()
                        .padding(horizontal = LunaSheetCardEdge, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (compact) tabs()
                    when (tab) {
                        GitReviewTab.Changes -> ChangesTab(state, status, expanded, { expanded = if (expanded == it) null else it }, onDiff, { ask = it }, onOpenUrl)
                        GitReviewTab.Branches -> BranchesTab(state, { ask = it })
                        GitReviewTab.Worktrees -> WorktreesTab(state, { ask = it })
                    }
                    if (compact) {
                        if (tab == GitReviewTab.Changes) ShipBar(state, status) { ask = it }
                        Messages(state, inset = 14.dp)
                    }
                }
                if (!compact) {
                    if (tab == GitReviewTab.Changes) {
                        Column(Modifier.fillMaxWidth().padding(start = LunaSheetCardEdge, end = LunaSheetCardEdge, top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShipBar(state, status) { ask = it }
                        }
                    }
                    Messages(state, inset = 26.dp)
                }
            }
        }
    }
    // A dialog left open goes with the sheet.
    LaunchedEffect(visible, state.phase) { if (!visible || state.phase != GitReviewPhase.Ready) ask = null }
    if (visible && state.phase == GitReviewPhase.Ready) GitReviewDialogs(state, ask, compact, onClose = { ask = null }, onAction = onAction, onDismissMessages = onDismissMessages)
}

@Composable
private fun gitReviewTabLabel(tab: GitReviewTab): String = stringResource(
    when (tab) {
        GitReviewTab.Changes -> Res.string.port4_gitreview4_tab_changes
        GitReviewTab.Branches -> Res.string.port4_gitreview4_tab_branches
        GitReviewTab.Worktrees -> Res.string.port4_gitreview4_tab_worktrees
    },
)

@Composable
private fun ChangesTab(
    state: GitReviewState,
    status: GitStatus,
    expanded: String?,
    onToggle: (String) -> Unit,
    onDiff: (String, Boolean) -> Unit,
    onAsk: (GitAsk) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val idle = state.busy == null
    BranchCard(state, status, onOpenUrl)
    val files = state.files
    when {
        files == null -> LunaSheetSkeleton(rows = 2)
        files.isEmpty() -> LunaSheetEmpty(
            Lucide.FolderGit2,
            stringResource(Res.string.port4_gitreview4_clean),
            body = stringResource(Res.string.port4_gitreview4_clean_body),
            tint = Theme[colors][tintMint],
        )
        else -> {
            LunaSheetGroup(stringResource(Res.string.port4_gitreview4_label_changes), count = files.size) {
                files.forEachIndexed { index, file ->
                    if (index > 0) LunaSheetDivider(start = 14.dp)
                    val unstaged = status.files.firstOrNull { it.path == file.path }?.unstaged ?: !file.staged
                    FileRow(
                        file = file,
                        unstaged = unstaged,
                        expanded = expanded == file.path,
                        diffs = state.diffs,
                        idle = idle,
                        onToggle = { onToggle(file.path) },
                        onDiff = onDiff,
                        onAsk = onAsk,
                    )
                }
            }
            ButtonRow {
                Button(stringResource(Res.string.port4_gitreview4_stage_all), onClick = { onAsk(GitAsk.Stage(null)) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = idle && (status.unstaged > 0 || status.untracked > 0), modifier = Modifier.weight(1f))
                Button(stringResource(Res.string.port4_gitreview4_unstage_all), onClick = { onAsk(GitAsk.Unstage(null)) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = idle && status.staged > 0, modifier = Modifier.weight(1f))
                Button(stringResource(Res.string.port4_gitreview4_discard_all), onClick = { onAsk(GitAsk.Discard(null)) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = idle && !discardPlan(files).empty, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Commit, Push and Open pull request, and why push or a pull request can't happen here. */
@Composable
private fun ShipBar(state: GitReviewState, status: GitStatus, onAsk: (GitAsk) -> Unit) {
    val idle = state.busy == null
    val target = state.pushTarget
    val known = target as? GitPushTarget.Known
    val pushable = known != null
    val pr = state.ship?.pr?.takeIf { it.url.isNotBlank() && it.state.equals("OPEN", ignoreCase = true) }
    ButtonRow {
        Button(stringResource(Res.string.port4_gitreview4_commit), onClick = { onAsk(GitAsk.Commit) }, size = ButtonSize.Small, enabled = idle && status.changed > 0 && status.conflicted == 0, loading = state.busy is GitAction.Commit, modifier = Modifier.weight(1f))
        Button(stringResource(Res.string.port4_gitreview4_push), onClick = { known?.let { onAsk(GitAsk.Push(it)) } }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = idle && pushable, loading = state.busy is GitAction.Push, modifier = Modifier.weight(1f))
        Button(
            stringResource(Res.string.port4_gitreview4_create_pr),
            onClick = { known?.let { onAsk(GitAsk.PullRequest(it)) } },
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            enabled = idle && known != null && state.ship?.ghReady == true && pr == null && !status.branch.isNullOrBlank() && status.branch != status.defaultBranch,
            loading = state.busy is GitAction.CreatePullRequest,
            modifier = Modifier.weight(1.4f),
        )
    }
    when (target) {
        GitPushTarget.NeedsPatch -> Callout(Lucide.CloudOff, stringResource(Res.string.port4_gitreview4_push_needs_patch))
        GitPushTarget.Detached -> Note(inset = 14.dp, words = stringResource(Res.string.port4_gitreview4_push_detached))
        is GitPushTarget.NoRemote -> Note(inset = 14.dp, words = stringResource(Res.string.port4_gitreview4_push_no_remote, target.remote))
        is GitPushTarget.Known -> {
            if (state.ship?.ghReady == false) Note(inset = 14.dp, words = stringResource(Res.string.port4_gitreview4_gh_not_ready))
        }
        null -> Unit
    }
}

/** The branch, how far it is from its upstream, where a push goes, and an open pull request. */
@Composable
private fun BranchCard(state: GitReviewState, status: GitStatus, onOpenUrl: (String) -> Unit) {
    val target = state.pushTarget
    val name = status.branch ?: stringResource(Res.string.port4_gitreview4_detached)
    val lines = buildList {
        if (status.ahead > 0 || status.behind > 0) add(stringResource(Res.string.port4_gitreview4_ahead_behind, status.ahead, status.behind))
        if (target is GitPushTarget.Known) add(stringResource(Res.string.port4_gitreview4_push_to, target.remote, target.url.substringAfter("://")))
    }
    LunaSheetGroup(null) {
        LunaSheetRow(
            name,
            subtitle = lines.joinToString("\n").ifEmpty { null },
            icon = Lucide.GitBranch,
            tint = Theme[colors][tintLilac],
            subtitleMaxLines = 3,
            trailing = if (status.branch != null && status.branch == status.defaultBranch) {
                { Tag(stringResource(Res.string.port4_gitreview4_default_tag)) }
            } else {
                null
            },
        )
        val pr = state.ship?.pr
        if (pr != null && pr.url.isNotBlank() && pr.number != null) {
            LunaSheetDivider()
            LunaSheetRow(
                stringResource(Res.string.port4_gitreview4_pr_open, pr.number ?: 0),
                subtitle = pr.url,
                icon = Lucide.GitPullRequest,
                tint = Theme[colors][tintMint],
                trailing = { Button(stringResource(Res.string.port4_gitreview4_view), onClick = { onOpenUrl(pr.url) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small) },
            )
        }
    }
}

@Composable
private fun FileRow(
    file: GitReviewFile,
    unstaged: Boolean,
    expanded: Boolean,
    diffs: Map<String, GitDiffLoad>,
    idle: Boolean,
    onToggle: () -> Unit,
    onDiff: (String, Boolean) -> Unit,
    onAsk: (GitAsk) -> Unit,
) {
    // The staged part and the working tree's part read apart; an untracked file reads as all added.
    val sides = buildList {
        if (file.staged) add(true)
        if (unstaged || !file.staged) add(false)
    }
    LaunchedEffect(expanded, sides, sides.map { GitReviewModel.diffKey(file.path, it) in diffs }) {
        if (expanded) sides.forEach { onDiff(file.path, it) }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .then(if (expanded) Modifier.background(Theme[colors][accentSoft]) else Modifier)
                .handCursor()
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusMark(file.status)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    file.path,
                    style = Theme[typography][code].copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = Theme[colors][dev.hermeskotlin.designsystem.text],
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(statusLabel(file.status), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                    if (file.added > 0) Text("+${file.added}", style = Theme[typography][code].copy(fontSize = 12.sp), color = Theme[colors][success], maxLines = 1)
                    if (file.removed > 0) Text("−${file.removed}", style = Theme[typography][code].copy(fontSize = 12.sp), color = Theme[colors][danger], maxLines = 1)
                }
            }
            if (file.staged) Tag(stringResource(Res.string.port4_gitreview4_staged_tag), gold = true)
            UnstyledIcon(
                if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = Theme[colors][if (expanded) accentText else textTertiary],
                modifier = Modifier.size(16.dp),
            )
        }
        if (expanded) {
            sides.forEach { staged ->
                val load = diffs[GitReviewModel.diffKey(file.path, staged)]
                if (sides.size > 1) {
                    Text(
                        stringResource(if (staged) Res.string.port4_gitreview4_diff_staged else Res.string.port4_gitreview4_diff_unstaged),
                        style = Theme[typography][label],
                        color = Theme[colors][textSecondary],
                        modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 4.dp),
                    )
                }
                Well {
                    when {
                        load == null || (load.text == null && load.error == null) ->
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { Spinner() }
                        load.error != null ->
                            CopyableOnDesktop { Text(load.error.orEmpty(), style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(14.dp)) }
                        load.text.isNullOrBlank() ->
                            Text(stringResource(Res.string.port4_gitreview4_diff_empty), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.padding(14.dp))
                        else -> DiffText(CheckpointDiff(stat = "", diff = load.text.orEmpty()))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (file.status == "A") {
                    Text(stringResource(Res.string.port4_gitreview4_staged_new_note), style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
                }
                if (file.staged) {
                    Button(stringResource(Res.string.port4_gitreview4_unstage), onClick = { onAsk(GitAsk.Unstage(file.path)) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = idle)
                }
                if (unstaged || !file.staged) {
                    Button(stringResource(Res.string.port4_gitreview4_stage), onClick = { onAsk(GitAsk.Stage(file.path)) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = idle)
                }
                if (file.status != "A") {
                    Button(stringResource(Res.string.port4_gitreview4_discard), onClick = { onAsk(GitAsk.Discard(file.path)) }, variant = ButtonVariant.Danger, size = ButtonSize.Small, enabled = idle)
                }
            }
        }
    }
}

/** Git's status letter in a small tinted square. */
@Composable
private fun StatusMark(letter: String) {
    val (ink, fill) = when (letter) {
        "?", "A" -> Theme[colors][success] to Theme[colors][successSoft]
        "D" -> Theme[colors][danger] to Theme[colors][dangerSoft]
        "U" -> Theme[colors][warning] to Theme[colors][warningSoft]
        else -> Theme[colors][accentText] to Theme[colors][accentSoft]
    }
    Box(Modifier.size(26.dp).background(fill, RoundedCornerShape(Theme[radii][radiusSmall])), contentAlignment = Alignment.Center) {
        Text(if (letter == "?") "U" else letter.take(1), style = Theme[typography][code].copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = ink, maxLines = 1)
    }
}

@Composable
private fun statusLabel(letter: String): String = stringResource(
    when (letter) {
        "?" -> Res.string.port4_gitreview4_status_untracked
        "A" -> Res.string.port4_gitreview4_status_added
        "D" -> Res.string.port4_gitreview4_status_deleted
        "R" -> Res.string.port4_gitreview4_status_renamed
        "U" -> Res.string.port4_gitreview4_status_conflict
        else -> Res.string.port4_gitreview4_status_modified
    },
)

@Composable
private fun BranchesTab(state: GitReviewState, onAsk: (GitAsk) -> Unit) {
    val branches = state.branches ?: return LunaSheetSkeleton(rows = 3)
    if (branches.isEmpty()) {
        LunaSheetEmpty(Lucide.GitBranch, stringResource(Res.string.port4_gitreview4_branches_empty), tint = Theme[colors][tintSilver])
        return
    }
    val current = state.status?.branch
    val (remote, local) = branches.partition { it.isRemote }
    BranchGroup(stringResource(Res.string.port4_gitreview4_branches_local), local, current, state.busy == null, onAsk)
    if (remote.isNotEmpty()) BranchGroup(stringResource(Res.string.port4_gitreview4_branches_remote), remote, current, false, onAsk)
}

@Composable
private fun BranchGroup(words: String, branches: List<GitBranchInfo>, current: String?, idle: Boolean, onAsk: (GitAsk) -> Unit) {
    if (branches.isEmpty()) return
    LunaSheetGroup(words, count = branches.size) {
        branches.forEachIndexed { index, branch ->
            if (index > 0) LunaSheetDivider()
            val isCurrent = branch.name == current
            // A branch checked out in another worktree can't be switched to here; a remote one isn't a local branch.
            val switchable = idle && !isCurrent && !branch.isRemote && !branch.checkedOut
            LunaSheetRow(
                branch.name,
                subtitle = when {
                    branch.isRemote -> stringResource(Res.string.port4_gitreview4_remote_branch)
                    branch.checkedOut && !isCurrent && branch.worktreePath != null -> stringResource(Res.string.port4_gitreview4_in_worktree, branch.worktreePath.orEmpty())
                    else -> null
                },
                icon = Lucide.GitBranch,
                tint = Theme[colors][if (isCurrent) tintLilac else tintSilver],
                selected = isCurrent,
                onClick = if (switchable) ({ onAsk(GitAsk.Switch(branch.name)) }) else null,
                trailing = when {
                    isCurrent -> ({ Tag(stringResource(Res.string.port4_gitreview4_current_tag), gold = true) })
                    branch.isDefault -> ({ Tag(stringResource(Res.string.port4_gitreview4_default_tag)) })
                    else -> null
                },
            )
        }
    }
}

@Composable
private fun WorktreesTab(state: GitReviewState, onAsk: (GitAsk) -> Unit) {
    val trees = state.worktrees ?: return LunaSheetSkeleton(rows = 2)
    val idle = state.busy == null
    if (trees.isNotEmpty()) {
        LunaSheetGroup(stringResource(Res.string.port4_gitreview4_tab_worktrees), count = trees.size) {
            trees.forEachIndexed { index, tree ->
                if (index > 0) LunaSheetDivider()
                WorktreeRow(tree, idle, onAsk)
            }
        }
    }
    ButtonRow {
        Button(
            stringResource(Res.string.port4_gitreview4_new_worktree),
            onClick = { onAsk(GitAsk.AddWorktree) },
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            enabled = idle,
            loading = state.busy is GitAction.AddWorktree,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun WorktreeRow(tree: GitWorktree, idle: Boolean, onAsk: (GitAsk) -> Unit) {
    val branch = when {
        tree.detached -> stringResource(Res.string.port4_gitreview4_worktree_detached)
        else -> tree.branch.orEmpty()
    }
    LunaSheetRow(
        tree.path.trimEnd('/').substringAfterLast('/').ifEmpty { tree.path },
        subtitle = listOf(branch, tree.path).filter { it.isNotBlank() }.joinToString("\n"),
        icon = Lucide.FolderGit2,
        tint = Theme[colors][if (tree.isMain) tintLilac else tintSky],
        subtitleMaxLines = 2,
        trailing = {
            when {
                tree.isMain -> Tag(stringResource(Res.string.port4_gitreview4_worktree_main), gold = true)
                tree.locked -> Tag(stringResource(Res.string.port4_gitreview4_worktree_locked))
                else -> Button(stringResource(Res.string.port4_gitreview4_remove), onClick = { onAsk(GitAsk.RemoveWorktree(tree.path)) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small, enabled = idle)
            }
        },
    )
}

/** The last action's outcome: git's own error words, or what went well. */
@Composable
private fun Messages(state: GitReviewState, inset: androidx.compose.ui.unit.Dp) {
    state.error?.takeIf { it.isNotBlank() && state.refusedRemoval == null }?.let { Note(it, error = true, inset = inset) }
    when (val notice = state.notice) {
        GitNotice.Committed -> Note(inset = inset, words = stringResource(Res.string.port4_gitreview4_notice_committed))
        is GitNotice.Pushed -> Note(inset = inset, words = stringResource(Res.string.port4_gitreview4_notice_pushed, notice.remote))
        is GitNotice.PullRequestOpened -> Note(inset = inset, words = stringResource(Res.string.port4_gitreview4_notice_pr) + if (notice.url.isNotBlank()) " " + notice.url else "")
        is GitNotice.Switched -> Note(inset = inset, words = stringResource(Res.string.port4_gitreview4_notice_switched, notice.branch))
        is GitNotice.WorktreeAdded -> Note(inset = inset, words = stringResource(Res.string.port4_gitreview4_notice_wt_added, notice.path))
        GitNotice.WorktreeRemoved -> Note(inset = inset, words = stringResource(Res.string.port4_gitreview4_notice_wt_removed))
        null -> Unit
    }
}

@Composable
private fun Note(words: String, error: Boolean = false, inset: androidx.compose.ui.unit.Dp = 14.dp) {
    CopyableOnDesktop {
        Text(
            words,
            style = Theme[typography][bodySmall],
            color = Theme[colors][if (error) danger else textSecondary],
            modifier = Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 2.dp),
        )
    }
}

@Composable
private fun ButtonRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/** Every confirm dialog, and the two questions the gateway's answer raises (low disk, a refused worktree removal). */
@Composable
private fun GitReviewDialogs(
    state: GitReviewState,
    ask: GitAsk?,
    compact: Boolean,
    onClose: () -> Unit,
    onAction: (GitAction) -> Unit,
    onDismissMessages: () -> Unit,
) {
    val status = state.status
    val files = state.files.orEmpty()
    val cancel = stringResource(Res.string.common_cancel)
    fun go(action: GitAction) {
        onClose()
        onAction(action)
    }
    when (ask) {
        is GitAsk.Stage -> Confirm(
            title = if (ask.file != null) stringResource(Res.string.port4_gitreview4_stage_title, ask.file) else stringResource(Res.string.port4_gitreview4_stage_all_title),
            message = if (ask.file != null) stringResource(Res.string.port4_gitreview4_stage_body) else stringResource(Res.string.port4_gitreview4_stage_all_body, status?.changed ?: files.size),
            confirm = stringResource(Res.string.port4_gitreview4_stage),
            cancel = cancel, compact = compact, onClose = onClose, onConfirm = { go(GitAction.Stage(ask.file)) },
        )
        is GitAsk.Unstage -> Confirm(
            title = if (ask.file != null) stringResource(Res.string.port4_gitreview4_unstage_title, ask.file) else stringResource(Res.string.port4_gitreview4_unstage_all_title),
            message = stringResource(if (ask.file != null) Res.string.port4_gitreview4_unstage_body else Res.string.port4_gitreview4_unstage_all_body),
            confirm = stringResource(Res.string.port4_gitreview4_unstage),
            cancel = cancel, compact = compact, onClose = onClose, onConfirm = { go(GitAction.Unstage(ask.file)) },
        )
        is GitAsk.Discard -> DiscardDialog(files, ask.file, compact, cancel, onClose) { go(GitAction.Discard(ask.file)) }
        GitAsk.Commit -> if (status != null) CommitDialog(status, compact, cancel, onClose) { message -> go(GitAction.Commit(message)) }
        is GitAsk.Push -> Confirm(
            title = stringResource(Res.string.port4_gitreview4_push_title),
            message = stringResource(if (ask.target.upstream != null) Res.string.port4_gitreview4_push_body_upstream else Res.string.port4_gitreview4_push_body_new),
            confirm = stringResource(Res.string.port4_gitreview4_push_button, ask.target.remote),
            cancel = cancel, compact = compact, onClose = onClose, onConfirm = { go(GitAction.Push(ask.target)) },
        ) {
            Destination(ask.target, upstream = ask.target.upstream ?: "${ask.target.remote}/${ask.target.branch}", newUpstream = ask.target.upstream == null)
        }
        is GitAsk.PullRequest -> Confirm(
            title = stringResource(Res.string.port4_gitreview4_pr_title),
            message = stringResource(Res.string.port4_gitreview4_pr_body),
            confirm = stringResource(Res.string.port4_gitreview4_create_pr),
            cancel = cancel, compact = compact, onClose = onClose, onConfirm = { go(GitAction.CreatePullRequest(ask.target)) },
        ) {
            Destination(ask.target)
        }
        is GitAsk.Switch -> Confirm(
            title = stringResource(Res.string.port4_gitreview4_switch_title, ask.branch),
            message = stringResource(Res.string.port4_gitreview4_switch_body),
            confirm = stringResource(Res.string.port4_gitreview4_switch_button),
            cancel = cancel, compact = compact, onClose = onClose, onConfirm = { go(GitAction.SwitchBranch(ask.branch)) },
        )
        GitAsk.AddWorktree -> AddWorktreeDialog(compact, cancel, onClose) { name -> go(GitAction.AddWorktree(name)) }
        is GitAsk.RemoveWorktree -> Confirm(
            title = stringResource(Res.string.port4_gitreview4_remove_title, ask.path.trimEnd('/').substringAfterLast('/')),
            message = stringResource(Res.string.port4_gitreview4_remove_body),
            confirm = stringResource(Res.string.port4_gitreview4_remove_button),
            cancel = cancel, compact = compact, onClose = onClose, danger = true, onConfirm = { go(GitAction.RemoveWorktree(ask.path, force = false)) },
        ) {
            CodeWell(ask.path, maxLines = 1)
        }
        null -> Unit
    }
    state.lowDiskWorktree?.let { refused ->
        Confirm(
            title = stringResource(Res.string.port4_gitreview4_lowdisk_title),
            message = stringResource(Res.string.port4_gitreview4_lowdisk_body),
            confirm = stringResource(Res.string.port4_gitreview4_lowdisk_button),
            cancel = cancel, compact = compact, onClose = onDismissMessages,
            onConfirm = { onDismissMessages(); onAction(refused.copy(ignoreDiskSpace = true)) },
        )
    }
    state.refusedRemoval?.let { refused ->
        Confirm(
            title = stringResource(Res.string.port4_gitreview4_force_title),
            message = stringResource(Res.string.port4_gitreview4_force_git_says),
            confirm = stringResource(Res.string.port4_gitreview4_force_button),
            cancel = cancel, compact = compact, onClose = onDismissMessages, danger = true,
            warning = stringResource(Res.string.port4_gitreview4_undo_never),
            onConfirm = { onDismissMessages(); onAction(refused.copy(force = true)) },
        ) {
            CodeWell(state.error.orEmpty(), maxLines = 4)
            DangerLine(stringResource(Res.string.port4_gitreview4_force_lost))
        }
    }
}

/**
 * Git review's confirm dialog: an opaque panel (the sheet's text never shows through), [warning] leading in red
 * under the title when the action can't be undone, then [message], [content], and Cancel and [confirm] as two
 * buttons of one size.
 */
@Composable
private fun Confirm(
    title: String,
    message: String?,
    confirm: String,
    cancel: String,
    compact: Boolean,
    onClose: () -> Unit,
    onConfirm: () -> Unit,
    danger: Boolean = false,
    enabled: Boolean = true,
    warning: String? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val size = if (compact) ButtonSize.Small else ButtonSize.Medium
    Dialog(
        visible = true,
        onDismissRequest = onClose,
        title = title,
        solid = true,
        actions = {
            Button(cancel, onClick = onClose, variant = ButtonVariant.Secondary, size = size, modifier = Modifier.weight(1f))
            Button(confirm, onClick = onConfirm, variant = if (danger) ButtonVariant.Danger else ButtonVariant.Primary, size = size, enabled = enabled, modifier = Modifier.weight(1f))
        },
        content = {
            Column(Modifier.weight(1f, fill = false).verticalScrollWithBar(), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                if (warning != null) WarningLead(warning)
                if (message != null) DialogNote(message)
                content()
            }
        },
    )
}

/** Discarding one file or all of them: what goes back to the last commit, what is deleted for good, and what stays. */
@Composable
private fun DiscardDialog(files: List<GitReviewFile>, file: String?, compact: Boolean, cancel: String, onClose: () -> Unit, onConfirm: () -> Unit) {
    val plan = discardPlan(files, file)
    val one = plan.deleted.singleOrNull()?.takeIf { file != null }
    val undo = stringResource(Res.string.port4_gitreview4_undo_never)
    val linesLost = stringResource(Res.string.port4_gitreview4_fact_lines)
    when {
        file != null && one != null -> Confirm(
            title = stringResource(Res.string.port4_gitreview4_delete_title, file),
            message = null,
            confirm = stringResource(Res.string.port4_gitreview4_delete_button),
            cancel = cancel, compact = compact, onClose = onClose, danger = true, warning = undo, onConfirm = onConfirm,
        ) {
            DangerLine(stringResource(Res.string.port4_gitreview4_delete_body))
            Facts(listOf(Fact(linesLost, plan.linesLost.toString())))
        }
        file != null -> {
            val restored = plan.restored.singleOrNull()
            Confirm(
                title = stringResource(Res.string.port4_gitreview4_discard_title, file),
                message = listOfNotNull(
                    stringResource(Res.string.port4_gitreview4_discard_body),
                    if (restored?.staged == true) stringResource(Res.string.port4_gitreview4_discard_staged_one) else null,
                    if (restored?.status == "D") stringResource(Res.string.port4_gitreview4_discard_back_one) else null,
                ).joinToString(" "),
                confirm = stringResource(Res.string.port4_gitreview4_discard_button),
                cancel = cancel, compact = compact, onClose = onClose, danger = true, warning = undo, onConfirm = onConfirm,
            ) {
                Facts(listOf(Fact(linesLost, plan.linesLost.toString())))
            }
        }
        else -> {
            val count = plan.restored.size + plan.deleted.size
            val also = listOfNotNull(
                if (plan.restored.any { it.staged }) stringResource(Res.string.port4_gitreview4_discard_all_staged) else null,
                if (plan.restored.any { it.status == "D" }) stringResource(Res.string.port4_gitreview4_discard_all_back) else null,
            )
            Confirm(
                title = stringResource(Res.string.port4_gitreview4_discard_all_title),
                message = null,
                confirm = pluralStringResource(Res.plurals.port4_gitreview4_discard_count, count, count),
                cancel = cancel, compact = compact, onClose = onClose, danger = true, enabled = !plan.empty, warning = undo, onConfirm = onConfirm,
            ) {
                Facts(
                    buildList {
                        if (plan.restored.isNotEmpty()) add(Fact(stringResource(Res.string.port4_gitreview4_fact_reverted), plan.restored.size.toString()))
                        add(Fact(linesLost, plan.linesLost.toString()))
                        if (plan.deleted.isNotEmpty()) add(Fact(stringResource(Res.string.port4_gitreview4_fact_deleted), plan.deleted.size.toString(), danger = true))
                    },
                )
                if (plan.deleted.isNotEmpty()) {
                    DangerLine(stringResource(Res.string.port4_gitreview4_discard_all_delete))
                    FileList(plan.deleted.map { it.path })
                }
                if (also.isNotEmpty()) DialogNote(also.joinToString(" "))
                if (plan.kept.isNotEmpty()) DialogNote(stringResource(Res.string.port4_gitreview4_discard_all_keep, plan.kept.size))
            }
        }
    }
}

/** Commit: the message, and exactly which files go in; with nothing staged, every changed file does. */
@Composable
private fun CommitDialog(status: GitStatus, compact: Boolean, cancel: String, onClose: () -> Unit, onConfirm: (String) -> Unit) {
    val plan = status.commitPlan()
    val field = rememberTextFieldState()
    val message = field.text.toString()
    Confirm(
        title = stringResource(Res.string.port4_gitreview4_commit_title),
        message = if (plan.stagesEverything) null else stringResource(Res.string.port4_gitreview4_commit_staged),
        confirm = pluralStringResource(Res.plurals.port4_gitreview4_commit_count, plan.count, plan.count),
        cancel = cancel,
        compact = compact,
        onClose = onClose,
        enabled = message.isNotBlank(),
        onConfirm = { onConfirm(message.trim()) },
    ) {
        if (plan.stagesEverything) Callout(Lucide.Info, stringResource(Res.string.port4_gitreview4_commit_everything))
        TextField(
            field,
            label = stringResource(Res.string.port4_gitreview4_commit_message),
            placeholder = stringResource(Res.string.port4_gitreview4_commit_hint),
            singleLine = false,
            maxLines = if (compact) 2 else 4,
            modifier = Modifier.fillMaxWidth(),
        )
        if (!compact) FileList(plan.files.sorted(), total = plan.count)
        // The cover screen keeps the field and the buttons in view.
        if (!compact) DialogNote(stringResource(Res.string.port4_gitreview4_commit_no_push))
    }
}

@Composable
private fun AddWorktreeDialog(compact: Boolean, cancel: String, onClose: () -> Unit, onConfirm: (String?) -> Unit) {
    val field = rememberTextFieldState()
    Confirm(
        title = stringResource(Res.string.port4_gitreview4_new_worktree),
        message = stringResource(Res.string.port4_gitreview4_add_body),
        confirm = stringResource(Res.string.port4_gitreview4_add_button),
        cancel = cancel,
        compact = compact,
        onClose = onClose,
        onConfirm = { onConfirm(field.text.toString().trim().ifEmpty { null }) },
    ) {
        TextField(field, label = stringResource(Res.string.port4_gitreview4_add_name), modifier = Modifier.fillMaxWidth())
    }
}

/** Where a push goes: the branch, the remote, its URL and the upstream, each on its own line in mono. */
@Composable
private fun Destination(target: GitPushTarget.Known, upstream: String? = null, newUpstream: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().background(Theme[colors][well], RoundedCornerShape(Theme[radii][radiusMedium])).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DestinationLine(stringResource(Res.string.port4_gitreview4_fact_branch), target.branch)
        DestinationLine(stringResource(Res.string.port4_gitreview4_fact_remote), target.remote)
        DestinationLine(stringResource(Res.string.port4_gitreview4_fact_url), target.url, maxLines = 3)
        if (upstream != null) {
            DestinationLine(stringResource(if (newUpstream) Res.string.port4_gitreview4_fact_new_upstream else Res.string.port4_gitreview4_fact_upstream), upstream)
        }
    }
}

@Composable
private fun DestinationLine(label: String, value: String, maxLines: Int = 1) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 2, modifier = Modifier.width(78.dp).padding(top = 1.dp))
        Text(
            value,
            style = Theme[typography][code].copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
            color = Theme[colors][dev.hermeskotlin.designsystem.text],
            maxLines = maxLines,
            overflow = if (maxLines == 1) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** "This can't be undone", leading the dialog in red with a warning sign. */
@Composable
private fun WarningLead(words: String) {
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][dangerSoft], RoundedCornerShape(Theme[radii][radiusMedium])).padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = Theme[colors][danger], modifier = Modifier.size(16.dp))
        Text(words, style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][danger])
    }
}

/** The part of an action that is gone for good, in red beside a bin. */
@Composable
private fun DangerLine(words: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UnstyledIcon(Lucide.Trash2, contentDescription = null, tint = Theme[colors][danger], modifier = Modifier.padding(top = 2.dp).size(15.dp))
        Text(words, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][danger])
    }
}

/** A plain fact the user should notice before going on, beside [icon]. */
@Composable
private fun Callout(icon: androidx.compose.ui.graphics.vector.ImageVector, words: String) {
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][warningSoft], RoundedCornerShape(Theme[radii][radiusMedium])).padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.padding(top = 2.dp).size(16.dp))
        Text(words, style = Theme[typography][bodySmall], color = Theme[colors][dev.hermeskotlin.designsystem.text])
    }
}

private data class Fact(val label: String, val value: String, val danger: Boolean = false, val mono: Boolean = false)

/** Short label-and-value rows in a well, so the numbers scan. */
@Composable
private fun Facts(facts: List<Fact>) {
    Column(
        Modifier.fillMaxWidth().background(Theme[colors][well], RoundedCornerShape(Theme[radii][radiusMedium])).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        facts.forEach { fact ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(fact.label, style = Theme[typography][bodySmall], color = Theme[colors][if (fact.danger) danger else textSecondary], modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    fact.value,
                    style = Theme[typography][code].copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][if (fact.danger) danger else dev.hermeskotlin.designsystem.text],
                    maxLines = 1,
                )
            }
        }
    }
}

/** One path or git's own words in mono, in a well; on one line, a path keeps its last folder's name in view. */
@Composable
private fun CodeWell(words: String, maxLines: Int = 2) {
    Text(
        words,
        style = Theme[typography][code].copy(fontSize = 12.sp),
        color = Theme[colors][if (maxLines == 1) dev.hermeskotlin.designsystem.text else textSecondary],
        maxLines = maxLines,
        overflow = if (maxLines == 1) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().background(Theme[colors][well], RoundedCornerShape(Theme[radii][radiusMedium])).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** Up to [LISTED_FILES] paths in mono, then "+N more". */
@Composable
private fun FileList(paths: List<String>, total: Int = paths.size) {
    Column(
        Modifier.fillMaxWidth().background(Theme[colors][well], RoundedCornerShape(Theme[radii][radiusMedium])).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        paths.take(LISTED_FILES).forEach { path ->
            Text(path, style = Theme[typography][code].copy(fontSize = 12.sp), color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
        val more = total - paths.take(LISTED_FILES).size
        if (more > 0) Text(stringResource(Res.string.port4_gitreview4_more, more), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

@Composable
private fun DialogNote(words: String) {
    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
}
