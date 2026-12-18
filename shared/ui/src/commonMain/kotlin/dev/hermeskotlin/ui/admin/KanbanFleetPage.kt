package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Route
import com.composables.icons.lucide.Save
import com.composables.icons.lucide.SquareKanban
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Zap
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.DelegationPresets
import dev.hermeskotlin.core.admin.DelegationPresetsApi
import dev.hermeskotlin.core.admin.KanbanAssignees
import dev.hermeskotlin.core.admin.KanbanBoards
import dev.hermeskotlin.core.admin.KanbanDiagnosticsList
import dev.hermeskotlin.core.admin.KanbanFleetApi
import dev.hermeskotlin.core.admin.KanbanOrchestration
import dev.hermeskotlin.core.admin.KanbanStats
import dev.hermeskotlin.core.admin.KanbanWorkers
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class KanbanFleetUiState(
    val boards: KanbanBoards? = null,
    /** The board looked at; null is the gateway's current one. */
    val board: String? = null,
    val stats: KanbanStats? = null,
    val workers: KanbanWorkers? = null,
    val diagnostics: KanbanDiagnosticsList? = null,
    val assignees: KanbanAssignees? = null,
    val orchestration: KanbanOrchestration? = null,
    val dispatch: List<String>? = null,
    val loading: Boolean = false,
    val loadError: AdminNotice? = null,
)

/** The Kanban plugin's fleet: boards, numbers, running workers, tasks in trouble, assignees, dispatch, orchestration. */
class KanbanFleetViewModel(private val api: KanbanFleetApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(KanbanFleetUiState())
    val state: StateFlow<KanbanFleetUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = KanbanFleetUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.boards(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { boards ->
            _state.update { it.copy(boards = boards, loading = false) }
            readBoard()
        }
    }

    fun pickBoard(slug: String) {
        _state.update { it.copy(board = slug, stats = null, workers = null, diagnostics = null, assignees = null, dispatch = null) }
        readBoard()
    }

    private fun readBoard() {
        val url = gateway ?: return
        val p = profile
        val board = _state.value.board
        fun ok() = gateway == url && profile == p && _state.value.board == board
        viewModelScope.launch {
            (api.stats(url, p, board) as? ApiResult.Success)?.value?.let { v -> if (ok()) _state.update { it.copy(stats = v) } }
            (api.workers(url, p, board) as? ApiResult.Success)?.value?.let { v -> if (ok()) _state.update { it.copy(workers = v) } }
            (api.diagnostics(url, p, board) as? ApiResult.Success)?.value?.let { v -> if (ok()) _state.update { it.copy(diagnostics = v) } }
            (api.assignees(url, p, board) as? ApiResult.Success)?.value?.let { v -> if (ok()) _state.update { it.copy(assignees = v) } }
            (api.orchestration(url, p) as? ApiResult.Success)?.value?.let { v -> if (ok()) _state.update { it.copy(orchestration = v) } }
        }
    }

    fun dispatch(dryRun: Boolean) {
        val board = _state.value.board
        act(if (dryRun) "dry-run" else "dispatch", { url, p -> api.dispatch(url, p, board, dryRun) }) { reply ->
            _state.update { it.copy(dispatch = KanbanFleetApi.dispatchSummary(reply)) }
            if (!dryRun) {
                notify(AdminNotice(res = Res.string.gwa3_kanban_dispatched))
                readBoard()
            }
        }
    }

    fun switchBoard(slug: String) = act("switch", { url, p -> api.switchBoard(url, p, slug) }) {
        notify(AdminNotice(res = Res.string.gwa3_kanban_switched, args = listOf(slug)))
        refresh()
    }

    fun setOrchestration(orchestrator: String? = null, assignee: String? = null, decompose: Boolean? = null, promote: Boolean? = null) =
        act("orchestration", { url, p -> api.setOrchestration(url, p, orchestrator, assignee, decompose, promote) }) { o ->
            _state.update { it.copy(orchestration = o) }
            notify(AdminNotice(res = Res.string.gwa3_saved))
        }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KanbanFleetPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: KanbanFleetViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    AdminScaffold(stringResource(Res.string.gwa3_kanban), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val boards = state.boards
        val error = state.loadError
        if (boards == null) {
            if (error != null) AdminLoadError(error.takeUnless { it.res == Res.string.gwadmin_not_on_gateway } ?: AdminNotice(res = Res.string.gwa3_kanban_missing, error = true), model::refresh)
            else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        // The board itself, natively: lanes, tasks, live changes (Kanban4BoardPage.kt).
        Kanban4BoardEntry(gateway, profile, onSessionExpired)
        val shownBoard = state.board ?: boards.current
        Section(stringResource(Res.string.gwa3_kanban_boards)) {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (b in boards.boards.filterNot { it.archived }) Chip("${b.label} · ${b.total}", selected = b.slug == shownBoard, onClick = { model.pickBoard(b.slug) })
            }
            boards.boards.firstOrNull { it.slug == shownBoard }?.let { b ->
                val facts = listOfNotNull(b.projectName, b.defaultWorkdir, if (b.current) stringResource(Res.string.gwa3_kanban_current) else null).joinToString(" · ")
                if (facts.isNotBlank()) AdminHint(facts)
                if (!b.current) {
                    AdminButtons {
                        val sw = stringResource(Res.string.gwa3_kanban_make_current)
                        val ask = AdminAsk(sw, stringResource(Res.string.gwa3_kanban_make_current_detail, b.label), sw) { model.switchBoard(b.slug) }
                        Button(sw, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, enabled = busy == null)
                    }
                }
            }
        }
        state.stats?.let { stats ->
            Section(stringResource(Res.string.gwa3_kanban_stats)) {
                AdminValueRow(stringResource(Res.string.gwa3_kanban_by_status), stats.byStatus.entries.joinToString(" · ") { "${it.key} ${it.value}" }.ifBlank { "0" })
                stats.oldestReadyAgeSeconds?.let {
                    Divider()
                    AdminValueRow(stringResource(Res.string.gwa3_kanban_oldest_ready), durationText(it), valueColor = if (it > 3_600) Theme[colors][warning] else null)
                }
            }
        }
        state.workers?.let { w ->
            Section(stringResource(Res.string.gwa3_kanban_workers, w.count)) {
                if (w.workers.isEmpty()) AdminHint(stringResource(Res.string.gwa3_kanban_no_workers))
                w.workers.forEachIndexed { i, worker ->
                    if (i > 0) Divider()
                    AdminItemRow(
                        title = worker.taskTitle ?: worker.taskId,
                        detail = listOfNotNull(worker.profile ?: worker.taskAssignee, worker.workerPid?.let { "pid $it" }).joinToString(" · "),
                        icon = Lucide.Zap,
                        extra = worker.taskId,
                    )
                }
            }
        }
        state.diagnostics?.takeIf { it.diagnostics.isNotEmpty() }?.let { d ->
            Section(stringResource(Res.string.gwa3_kanban_trouble, d.count)) {
                d.diagnostics.forEachIndexed { i, task ->
                    if (i > 0) Divider()
                    val first = task.diagnostics.firstOrNull()
                    AdminItemRow(
                        title = task.taskTitle ?: task.taskId,
                        detail = task.diagnostics.joinToString("\n") { listOfNotNull(it.severity, it.text, it.detail).joinToString(" · ") },
                        icon = Lucide.TriangleAlert,
                        extra = listOfNotNull(task.taskStatus, task.taskAssignee).joinToString(" · "),
                        extraColor = if (first?.severity == "warning") Theme[colors][warning] else Theme[colors][danger],
                    )
                    task.diagnostics.flatMap { it.actions }.mapNotNull { it.command }.distinct().forEach { AdminValueRow(stringResource(Res.string.gwa3_doctor_command), it, mono = true) }
                }
            }
        }
        state.assignees?.let { a ->
            Section(stringResource(Res.string.gwa3_kanban_assignees)) {
                a.assignees.forEachIndexed { i, who ->
                    if (i > 0) Divider()
                    AdminItemRow(title = who.name, detail = who.counts.entries.joinToString(" · ") { "${it.key} ${it.value}" }, icon = Lucide.Users)
                }
            }
        }
        Section(stringResource(Res.string.gwa3_kanban_dispatch)) {
            AdminHint(stringResource(Res.string.gwa3_kanban_dispatch_hint))
            AdminButtons {
                Button(stringResource(Res.string.gwa3_kanban_dry_run), onClick = { model.dispatch(dryRun = true) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, enabled = busy == null, loading = busy == "dry-run")
                val go = stringResource(Res.string.gwa3_kanban_dispatch_now)
                val ask = AdminAsk(go, stringResource(Res.string.gwa3_kanban_dispatch_detail), go) { model.dispatch(dryRun = false) }
                Button(go, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, leadingIcon = Lucide.Play, enabled = busy == null, loading = busy == "dispatch")
            }
            state.dispatch?.let { AdminOutput(it) }
        }
        state.orchestration?.let { o -> OrchestrationSection(o, busy, confirm, forms, model) }
    }
    AdminConfirmDialog(confirm)
    AdminFormDialog(forms.form, forms::dismiss)
}

@Composable
private fun OrchestrationSection(o: KanbanOrchestration, busy: String?, confirm: AdminConfirmState, forms: AdminFormState, model: KanbanFleetViewModel) {
    val saveWord = stringResource(Res.string.gwa3_save)
    Section(stringResource(Res.string.gwa3_kanban_orchestration)) {
        val orchestrator = stringResource(Res.string.gwa3_kanban_orchestrator)
        AdminItemRow(title = orchestrator, detail = o.orchestratorProfile.ifBlank { o.resolvedOrchestratorProfile.orEmpty() }, icon = Lucide.SquareKanban) {
            val form = AdminForm(orchestrator, stringResource(Res.string.gwa3_kanban_profile_hint), listOf(AdminField("v", orchestrator, initial = o.orchestratorProfile, required = false)), stringResource(Res.string.gwa3_save)) { v -> model.setOrchestration(orchestrator = v["v"].orEmpty()) }
            IconButton(Lucide.Pencil, contentDescription = orchestrator, onClick = { forms.open(form) }, enabled = busy == null)
        }
        Divider()
        val assignee = stringResource(Res.string.gwa3_kanban_default_assignee)
        AdminItemRow(title = assignee, detail = o.defaultAssignee.ifBlank { o.resolvedDefaultAssignee.orEmpty() }, icon = Lucide.Users) {
            val form = AdminForm(assignee, stringResource(Res.string.gwa3_kanban_profile_hint), listOf(AdminField("v", assignee, initial = o.defaultAssignee, required = false)), stringResource(Res.string.gwa3_save)) { v -> model.setOrchestration(assignee = v["v"].orEmpty()) }
            IconButton(Lucide.Pencil, contentDescription = assignee, onClick = { forms.open(form) }, enabled = busy == null)
        }
        Divider()
        val decompose = stringResource(Res.string.gwa3_kanban_auto_decompose)
        val decomposeDetail = stringResource(Res.string.gwa3_kanban_change_detail, decompose)
        SwitchRow(decompose, null, checked = o.autoDecompose, onCheckedChange = { on -> confirm.ask(AdminAsk(decompose, decomposeDetail, saveWord) { model.setOrchestration(decompose = on) }) }, enabled = busy == null)
        Divider()
        val promote = stringResource(Res.string.gwa3_kanban_auto_promote)
        val promoteDetail = stringResource(Res.string.gwa3_kanban_change_detail, promote)
        SwitchRow(promote, null, checked = o.autoPromoteChildren, onCheckedChange = { on -> confirm.ask(AdminAsk(promote, promoteDetail, saveWord) { model.setOrchestration(promote = on) }) }, enabled = busy == null)
    }
}

/** A wait in seconds as "3 h 20 min" / "45 min" / "30 s". */
internal fun durationText(seconds: Long): String = when {
    seconds >= 3_600 -> "${seconds / 3_600} h ${seconds % 3_600 / 60} min"
    seconds >= 60 -> "${seconds / 60} min"
    else -> "$seconds s"
}
