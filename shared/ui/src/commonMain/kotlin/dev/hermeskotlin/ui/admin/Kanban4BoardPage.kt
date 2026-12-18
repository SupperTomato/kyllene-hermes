package dev.hermeskotlin.ui.admin

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import com.composeunstyled.UnstyledIcon
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Flag
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.ArrowRightLeft
import com.composables.icons.lucide.File
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.SquareKanban
import com.composables.icons.lucide.UserRound
import com.composables.icons.lucide.Zap
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.kanban4.Kanban4BoardView
import dev.hermeskotlin.core.kanban4.Kanban4Task
import dev.hermeskotlin.core.kanban4.Kanban4TaskDetail
import dev.hermeskotlin.core.kanban4.Kanban4Workflow
import dev.hermeskotlin.core.kanban4.kanban4Age
import dev.hermeskotlin.core.kanban4.kanban4Warnings
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.chat.GatewayFileViewer
import dev.hermeskotlin.ui.chat.fileDownload
import dev.hermeskotlin.ui.chat.fileLoad
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.mp.KoinPlatform

/** Each lane's name in the user's language. */
internal val KANBAN4_LANE_NAMES: Map<String, StringResource> = mapOf(
    "triage" to Res.string.files4_kanban_lane_triage,
    "todo" to Res.string.files4_kanban_lane_todo,
    "scheduled" to Res.string.files4_kanban_lane_scheduled,
    "ready" to Res.string.files4_kanban_lane_ready,
    "running" to Res.string.files4_kanban_lane_running,
    "blocked" to Res.string.files4_kanban_lane_blocked,
    "review" to Res.string.files4_kanban_lane_review,
    "done" to Res.string.files4_kanban_lane_done,
)

@Composable
internal fun kanban4LaneName(lane: String): String = KANBAN4_LANE_NAMES[lane]?.let { stringResource(it) } ?: lane

/** Gateway admin › Kanban's way to the board: a button that opens [Kanban4BoardPage] over the fleet page. */
@Composable
internal fun Kanban4BoardEntry(gateway: GatewayUrl, profile: String?, onSessionExpired: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Section(stringResource(Res.string.files4_kanban_board)) {
        AdminHint(stringResource(Res.string.files4_kanban_board_hint))
        AdminButtons {
            Button(stringResource(Res.string.files4_kanban_open_board), onClick = { open = true }, size = ButtonSize.Small, leadingIcon = Lucide.SquareKanban)
        }
    }
    if (open) Kanban4BoardPage(gateway, profile, onBack = { open = false }, onSessionExpired = onSessionExpired)
}

/** The native board, over the screen (from Gateway admin › Kanban): it reads the board only while it's open. */
@Composable
internal fun Kanban4BoardPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: Kanban4BoardViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    // The live tail runs while the page is open, for the board shown (a new board opens a new socket).
    LaunchedEffect(model, state.shownBoard, state.view != null) { if (state.view != null) model.follow() }
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    val words = rememberKanban4Words()
    val moveWords = rememberKanban4MoveWords()
    Dialog(onDismissRequest = onBack, properties = fullScreenDialogProperties()) {
        AdminScaffold(stringResource(Res.string.files4_kanban_board), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
            val boards = state.boards
            val error = state.loadError
            if (boards == null || (state.view == null && error != null)) {
                if (error != null) AdminLoadError(error.takeUnless { it.res == Res.string.gwadmin_not_on_gateway } ?: AdminNotice(res = Res.string.gwa3_kanban_missing, error = true), model::refresh)
                else AdminLoading()
                return@AdminScaffold
            }
            AdminNoticeLine(notice)
            Kanban4BoardView(
                state = state,
                busy = busy != null,
                onPickBoard = model::pickBoard,
                onPickLane = model::pickLane,
                onOpen = model::openTask,
                onNewTask = { forms.open(kanban4NewTaskForm(words, state.view, model)) },
                onNewBoard = { forms.open(kanban4NameForm(words, null, model)) },
                onRename = { slug, name -> forms.open(kanban4NameForm(words, slug to name, model)) },
                onArchive = { slug, name -> confirm.ask(kanban4ArchiveAsk(words, slug, name, model)) },
                onMove = { task -> kanban4MoveForm(task, moveWords, model)?.let(forms::open) },
            )
        }
        AdminConfirmDialog(confirm)
        AdminFormDialog(forms.form, forms::dismiss)
        if (state.open != null) {
            Kanban4TaskSheet(gateway, profile, state, busy != null, model, onClose = model::closeTask)
        }
    }
}

/**
 * The board drawn from [state]: the board switcher (each board, New board, and Rename and Archive for the one shown),
 * the lanes with their counts, and the chosen lane's cards. Pure, for previews and snapshots.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Kanban4BoardView(
    state: Kanban4UiState,
    busy: Boolean,
    onPickBoard: (String) -> Unit,
    onPickLane: (String) -> Unit,
    onOpen: (String) -> Unit,
    onNewTask: () -> Unit,
    onNewBoard: () -> Unit,
    onRename: (slug: String, name: String) -> Unit,
    onArchive: (slug: String, name: String) -> Unit,
    /** Move on each card that can move: the same Move as in the task's sheet. Null: no button. */
    onMove: ((Kanban4Task) -> Unit)? = null,
) {
    val boards = state.boards
    val shown = state.shownBoard
    Section(stringResource(Res.string.files4_kanban_boards)) {
        FlowRow(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            boards?.boards.orEmpty().filterNot { it.archived }.forEach { b -> Chip(b.label, selected = b.slug == shown, onClick = { onPickBoard(b.slug) }, count = b.total) }
        }
        // Right under the chips they act on: no band of padding between the two.
        LunaHermesActions(Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 12.dp)) {
            Button(stringResource(Res.string.files4_kanban_new_board), onClick = onNewBoard, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.Plus, enabled = !busy)
            boards?.boards?.firstOrNull { it.slug == shown }?.let { b ->
                Button(stringResource(Res.string.files4_kanban_rename_board), onClick = { onRename(b.slug, b.label) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.Pencil, enabled = !busy)
                if (b.slug != "default") {
                    Button(stringResource(Res.string.files4_kanban_archive_board), onClick = { onArchive(b.slug, b.label) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.Archive, enabled = !busy)
                }
            }
        }
    }
    val view = state.view
    if (view == null) {
        AdminLoading()
        return
    }
    val lanes = remember(view) { Kanban4Workflow.lanes(view) }
    Section(stringResource(Res.string.files4_kanban_lanes)) {
        // The lanes on a grid of equal cells, three across: their edges line up row under row.
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 2.dp)) {
            lanes.chunked(KANBAN4_LANE_COLUMNS).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { lane -> Kanban4LaneCell(kanban4LaneName(lane.name), lane.tasks.size, lane.name == state.lane, { onPickLane(lane.name) }, Modifier.weight(1f)) }
                    repeat(KANBAN4_LANE_COLUMNS - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
        AdminHint(stringResource(if (state.live) Res.string.files4_kanban_live else Res.string.files4_kanban_not_live))
        AdminButtons {
            Button(stringResource(Res.string.files4_kanban_new_task), onClick = onNewTask, size = ButtonSize.Small, leadingIcon = Lucide.Plus, enabled = !busy)
        }
    }
    val cards = lanes.firstOrNull { it.name == state.lane }?.tasks.orEmpty()
    Section(kanban4LaneName(state.lane)) {
        if (cards.isEmpty()) AdminHint(stringResource(Res.string.files4_kanban_lane_empty))
        cards.forEachIndexed { i, task ->
            if (i > 0) Divider()
            val move = onMove?.takeIf { !busy && Kanban4Workflow.movesFrom(task.status).isNotEmpty() }
            Kanban4Card(task, view, onClick = { onOpen(task.id) }, onMove = move?.let { { it(task) } })
        }
    }
}

private const val KANBAN4_LANE_COLUMNS = 3

/** A lane on the grid: the chips' pill, filling its cell, with the lane's count; selected in the accent. */
@Composable
private fun Kanban4LaneCell(name: String, count: Int, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val shape = CircleShape
    val ink = if (selected) Theme[colors][accentText] else Theme[colors][textSecondary]
    Box(
        modifier.heightIn(min = 48.dp).handCursor().clickable(role = Role.Tab, onClick = onClick).semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 34.dp).clip(shape)
                .border(1.dp, if (selected) Theme[colors][accentStroke] else Theme[colors][stroke], shape)
                .background(if (selected) Theme[colors][accentSoft] else Theme[colors][surface], shape)
                .padding(horizontal = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name,
                style = Theme[typography][bodySmall].copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(count.toString(), style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = if (selected) ink else Theme[colors][accentText], maxLines = 1)
        }
    }
}

/**
 * One card: the title, then its facts each with its own icon (who, priority, comments, progress, age), warnings and
 * the latest summary; Move on the right when the task can move, and a chevron for the rest of it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Kanban4Card(task: Kanban4Task, view: Kanban4BoardView, onClick: () -> Unit, onMove: (() -> Unit)?) {
    val now = view.now ?: 0L
    val facts = listOfNotNull(
        task.assignee?.let { Lucide.UserRound to it },
        task.priority.takeIf { it != 0 }?.let { Lucide.Flag to stringResource(Res.string.pl4_kanban_priority, it) },
        task.commentCount.takeIf { it > 0 }?.let { Lucide.MessageSquare to it.toString() },
        task.progress?.takeIf { it.total > 0 }?.let { Lucide.ListChecks to stringResource(Res.string.pl4_kanban_progress, it.done, it.total) },
        kanban4Age(task.startedAt ?: task.createdAt, now)?.takeIf { now > 0 }?.let { Lucide.Clock to it },
    )
    val warnings = kanban4Warnings(task)
    Row(
        Modifier.fillMaxWidth().handCursor().clickable(role = Role.Button, onClick = onClick).padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(task.title.ifBlank { task.id }, style = Theme[typography][body], color = Theme[colors][textColor], maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (facts.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    facts.forEach { (icon, words) -> Kanban4Fact(icon, words) }
                }
            }
            if (warnings > 0) Kanban4Fact(Lucide.TriangleAlert, stringResource(Res.string.files4_kanban_warnings, warnings), Theme[colors][warning])
            task.latestSummary?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (onMove != null) {
                Button(stringResource(Res.string.files4_kanban_move), onClick = onMove, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.ArrowRightLeft)
            }
        }
        UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.align(Alignment.CenterVertically).size(18.dp))
    }
}

/** One fact on a card: a small icon and its words. */
@Composable
private fun Kanban4Fact(icon: androidx.compose.ui.graphics.vector.ImageVector, words: String, tint: androidx.compose.ui.graphics.Color = Theme[colors][textSecondary]) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
        Text(words, style = Theme[typography][caption], color = tint, maxLines = 1)
    }
}

/** A task's sheet: what it is, Move, Assign and Comment, then its comments, runs, files and events. */
@Composable
private fun Kanban4TaskSheet(gateway: GatewayUrl, profile: String?, state: Kanban4UiState, busy: Boolean, model: Kanban4BoardViewModel, onClose: () -> Unit) {
    val forms = rememberAdminForm()
    var viewing by remember { mutableStateOf<GatewayFile?>(null) }
    val media = remember { KoinPlatform.getKoinOrNull()?.getOrNull<MediaApi>() }
    val task = state.detail?.task ?: state.open?.let { state.view?.task(it) } ?: return
    val moveWords = rememberKanban4MoveWords()
    val assignTitle = stringResource(Res.string.files4_kanban_assign)
    val assignHint = stringResource(Res.string.files4_kanban_assign_hint, state.view?.assignees.orEmpty().joinToString(", ").ifEmpty { "—" })
    val commentTitle = stringResource(Res.string.files4_kanban_comment)
    val save = stringResource(Res.string.gwa3_save)
    Dialog(onDismissRequest = onClose, properties = fullScreenDialogProperties()) {
        AdminScaffold(task.title.ifBlank { task.id }, onClose, subtitle = task.id) {
            Kanban4TaskDetailView(
                task = task,
                detail = state.detail,
                now = state.view?.now ?: 0L,
                busy = busy,
                onMove = { kanban4MoveForm(task, moveWords, model)?.let(forms::open) },
                canMove = Kanban4Workflow.movesFrom(task.status).isNotEmpty(),
                onAssign = {
                    forms.open(AdminForm(assignTitle, assignHint, listOf(AdminField("who", assignTitle, initial = task.assignee.orEmpty(), required = false)), save) { v -> model.assign(task.id, v["who"].orEmpty()) })
                },
                onComment = {
                    forms.open(AdminForm(commentTitle, null, listOf(AdminField("body", commentTitle, multiline = true)), save) { v -> model.comment(task.id, v["body"].orEmpty()) })
                },
                onFile = { path -> viewing = GatewayFile(path) },
            )
        }
        AdminFormDialog(forms.form, forms::dismiss)
        val open = viewing
        if (open != null && media != null) {
            GatewayFileViewer(
                open,
                onDismiss = { viewing = null },
                load = { media.fileLoad(gateway, it, profile) },
                download = { media.fileDownload(gateway, it, profile) },
            )
        }
    }
}

/** The sheet's contents, from the task and what was read of it. Pure, for previews and snapshots. */
@Composable
internal fun Kanban4TaskDetailView(
    task: Kanban4Task,
    detail: Kanban4TaskDetail?,
    now: Long,
    busy: Boolean,
    onMove: () -> Unit,
    canMove: Boolean,
    onAssign: () -> Unit,
    onComment: () -> Unit,
    onFile: (String) -> Unit,
) {
    Section(stringResource(Res.string.files4_kanban_task)) {
        AdminValueRow(stringResource(Res.string.files4_kanban_status), kanban4LaneName(task.status))
        Divider()
        AdminValueRow(stringResource(Res.string.files4_kanban_assignee), task.assignee ?: stringResource(Res.string.files4_kanban_nobody))
        if (task.priority != 0) {
            Divider()
            AdminValueRow(stringResource(Res.string.files4_kanban_priority), "P${task.priority}")
        }
        AdminButtons {
            Button(stringResource(Res.string.files4_kanban_move), onClick = onMove, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.ArrowRightLeft, enabled = canMove && !busy)
            Button(stringResource(Res.string.files4_kanban_assign), onClick = onAssign, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.UserRound, enabled = !busy)
            Button(stringResource(Res.string.files4_kanban_comment), onClick = onComment, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.MessageSquare, enabled = !busy)
        }
    }
    val words = listOfNotNull(task.body, task.latestSummary, task.result).filter { it.isNotBlank() }.distinct()
    if (words.isNotEmpty()) {
        Section(stringResource(Res.string.files4_kanban_about)) {
            words.forEachIndexed { i, it ->
                if (i > 0) Divider()
                Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
    }
    if (detail == null) {
        AdminLoading()
        return
    }
    Section(stringResource(Res.string.files4_kanban_comments, detail.comments.size)) {
        if (detail.comments.isEmpty()) AdminHint(stringResource(Res.string.files4_kanban_none))
        detail.comments.forEachIndexed { i, c ->
            if (i > 0) Divider()
            AdminItemRow(title = c.body, detail = listOfNotNull(c.author, kanban4Age(c.createdAt, now)?.takeIf { now > 0 }).joinToString(" · "), icon = Lucide.MessageSquare)
        }
    }
    if (detail.runs.isNotEmpty()) {
        Section(stringResource(Res.string.files4_kanban_runs, detail.runs.size)) {
            detail.runs.asReversed().forEachIndexed { i, r ->
                if (i > 0) Divider()
                AdminItemRow(
                    title = listOfNotNull(r.profile, r.outcome ?: r.status).joinToString(" · "),
                    detail = r.summary ?: r.error,
                    icon = Lucide.Zap,
                    extra = kanban4Age(r.startedAt, now)?.takeIf { now > 0 },
                    extraColor = if (r.error != null) Theme[colors][danger] else null,
                )
            }
        }
    }
    if (detail.attachments.isNotEmpty()) {
        Section(stringResource(Res.string.files4_kanban_files, detail.attachments.size)) {
            detail.attachments.forEachIndexed { i, a ->
                if (i > 0) Divider()
                Row(
                    Modifier.fillMaxWidth().handCursor().clickable(enabled = a.storedPath != null, role = Role.Button) { a.storedPath?.let(onFile) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TintedIcon(Lucide.File, Theme[colors][tintSilver])
                    Column(Modifier.weight(1f)) {
                        Text(a.filename, style = Theme[typography][body], color = Theme[colors][textColor], maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        a.size?.let { Text(bytesText(it), style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
                    }
                }
            }
        }
    }
    if (detail.events.isNotEmpty()) {
        Section(stringResource(Res.string.files4_kanban_events)) {
            detail.events.takeLast(KANBAN4_EVENTS_SHOWN).asReversed().forEachIndexed { i, e ->
                if (i > 0) Divider()
                AdminItemRow(title = e.kind.replace('_', ' '), extra = kanban4Age(e.createdAt, now)?.takeIf { now > 0 })
            }
        }
    }
}

private const val KANBAN4_EVENTS_SHOWN = 20

/** Move's words, read in composition: the form is built in a callback. */
internal class Kanban4MoveWords(val title: String, val confirm: String, val lanes: Map<String, String>)

@Composable
internal fun rememberKanban4MoveWords(): Kanban4MoveWords = Kanban4MoveWords(
    stringResource(Res.string.files4_kanban_move),
    stringResource(Res.string.files4_kanban_move_confirm),
    Kanban4Workflow.LANES.associateWith { kanban4LaneName(it) },
)

/** Move: the lanes [task] may go to next; null when it can't move. The card and the task's sheet open the same one. */
private fun kanban4MoveForm(task: Kanban4Task, words: Kanban4MoveWords, model: Kanban4BoardViewModel): AdminForm? {
    val moves = Kanban4Workflow.movesFrom(task.status)
    if (moves.isEmpty()) return null
    return AdminForm(
        words.title, null,
        listOf(AdminField("lane", words.title, options = moves.map { words.lanes.getValue(it) })),
        words.confirm,
    ) { v -> moves.firstOrNull { words.lanes[it] == v["lane"] }?.let { model.move(task.id, it) } }
}

private fun kanban4NewTaskForm(words: Kanban4Words, view: Kanban4BoardView?, model: Kanban4BoardViewModel): AdminForm = AdminForm(
    title = words.newTask,
    message = null,
    fields = listOf(
        AdminField("title", words.title),
        AdminField("body", words.body, required = false, multiline = true),
        AdminField("who", words.assignee, required = false, supporting = view?.assignees?.joinToString(", ")),
    ),
    confirm = words.create,
) { v -> model.create(v["title"].orEmpty(), v["body"].orEmpty(), v["who"].orEmpty()) }

private fun kanban4NameForm(words: Kanban4Words, board: Pair<String, String>?, model: Kanban4BoardViewModel): AdminForm = AdminForm(
    title = if (board == null) words.newBoard else words.rename,
    message = null,
    fields = listOf(AdminField("name", words.name, initial = board?.second.orEmpty())),
    confirm = words.save,
) { v -> if (board == null) model.createBoard(v["name"].orEmpty()) else model.renameBoard(board.first, v["name"].orEmpty()) }

private fun kanban4ArchiveAsk(words: Kanban4Words, slug: String, name: String, model: Kanban4BoardViewModel): AdminAsk =
    AdminAsk(words.archive, words.archiveDetail.replace("%1\$s", name), words.archive, destructive = true) { model.archiveBoard(slug) }

/** The forms' words in the language shown, read in composition (the forms are built in callbacks). */
internal class Kanban4Words(
    val newTask: String, val title: String, val body: String, val assignee: String, val create: String,
    val newBoard: String, val rename: String, val name: String, val save: String, val archive: String,
    val archiveDetail: String,
)

@Composable
internal fun rememberKanban4Words(): Kanban4Words {
    val archiveDetail = stringResource(Res.string.files4_kanban_archive_detail, "%1\$s")
    return Kanban4Words(
        newTask = stringResource(Res.string.files4_kanban_new_task),
        title = stringResource(Res.string.files4_kanban_title),
        body = stringResource(Res.string.files4_kanban_body),
        assignee = stringResource(Res.string.files4_kanban_assignee),
        create = stringResource(Res.string.files4_kanban_create),
        newBoard = stringResource(Res.string.files4_kanban_new_board),
        rename = stringResource(Res.string.files4_kanban_rename_board),
        name = stringResource(Res.string.files4_kanban_name),
        save = stringResource(Res.string.gwa3_save),
        archive = stringResource(Res.string.files4_kanban_archive_board),
        archiveDetail = archiveDetail,
    )
}
