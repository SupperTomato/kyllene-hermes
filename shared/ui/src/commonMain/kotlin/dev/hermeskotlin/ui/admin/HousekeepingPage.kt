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
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Eraser
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Search
import dev.hermeskotlin.core.admin.ForeignSession
import dev.hermeskotlin.core.admin.ForeignSessionsApi
import dev.hermeskotlin.core.admin.HousekeepingApi
import dev.hermeskotlin.core.admin.PruneResult
import dev.hermeskotlin.core.admin.SessionStats
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class HousekeepingUiState(
    val stats: SessionStats? = null,
    val emptyCount: Int? = null,
    val loadError: AdminNotice? = null,
    val loading: Boolean = false,
    val pruneDays: Int = 90,
    /** What a dry run found for [pruneDays]; a prune is only offered once it's known. */
    val preview: PruneResult? = null,
    val foreign: List<ForeignSession>? = null,
)

/** Counts, deleting empty chats, pruning old ones (previewed first), and bringing in other agents' chats. */
class HousekeepingViewModel(
    private val api: HousekeepingApi,
    private val foreign: ForeignSessionsApi,
    diagnostics: DiagnosticsLog?,
) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(HousekeepingUiState())
    val state: StateFlow<HousekeepingUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = HousekeepingUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null, preview = null) }
        load({ url, p -> api.stats(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { stats ->
            _state.update { it.copy(stats = stats, loading = false) }
            val url = gateway ?: return@load
            val p = profile
            viewModelScope.launch {
                (api.emptyCount(url, p) as? ApiResult.Success)?.value?.let { n -> if (gateway == url) _state.update { it.copy(emptyCount = n) } }
            }
        }
    }

    fun deleteEmpty() = act("empty", { url, p -> api.deleteEmpty(url, p) }) { n ->
        notify(AdminNotice(res = Res.string.gwadmin_sessions_empty_deleted, args = listOf(n)))
        refresh()
    }

    fun pickDays(days: Int) = _state.update { it.copy(pruneDays = days, preview = null) }

    fun preview() {
        val days = _state.value.pruneDays
        act("preview", { url, p -> api.prune(url, p, days, dryRun = true) }) { result -> if (_state.value.pruneDays == days) _state.update { it.copy(preview = result) } }
    }

    fun prune() {
        val days = _state.value.pruneDays
        act("prune", { url, p -> api.prune(url, p, days, dryRun = false) }) { result ->
            notify(AdminNotice(res = Res.string.gwadmin_sessions_pruned, args = listOf(result.removed)))
            refresh()
        }
    }

    fun listForeign() = actRpc("foreign", { url, p -> foreign.list(url, p) }) { found -> _state.update { it.copy(foreign = found.sessions) } }

    fun importForeign(session: ForeignSession) = actRpc("import:${session.id}", { url, p -> foreign.import(url, p, session.id) }) { (_, already) ->
        notify(AdminNotice(res = if (already) Res.string.gwadmin_foreign_already else Res.string.gwadmin_foreign_imported, args = listOf(session.title)))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HousekeepingPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: HousekeepingViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    AdminScaffold(stringResource(Res.string.gwadmin_sessions), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val stats = state.stats
        val error = state.loadError
        if (stats == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        Section(stringResource(Res.string.gwadmin_sessions_stats)) {
            AdminValueRow(stringResource(Res.string.gwadmin_sessions_total), stringResource(Res.string.gwadmin_sessions_total_value, stats.total, stats.archived, stats.messages.toString()))
            if (stats.bySource.isNotEmpty()) {
                Divider()
                AdminValueRow(stringResource(Res.string.gwadmin_sessions_by_source), stats.bySource.entries.sortedByDescending { it.value }.joinToString(" · ") { "${it.key} ${it.value}" })
            }
        }
        Section(stringResource(Res.string.gwadmin_sessions_tidy)) {
            val empty = state.emptyCount ?: 0
            AdminValueRow(stringResource(Res.string.gwadmin_sessions_empty), stringResource(Res.string.gwadmin_sessions_empty_value, empty))
            if (empty > 0) {
                AdminButtons {
                    val delete = stringResource(Res.string.gwadmin_sessions_empty_delete)
                    val ask = AdminAsk(delete, stringResource(Res.string.gwadmin_sessions_empty_delete_detail, empty), delete, destructive = true, run = model::deleteEmpty)
                    Button(delete, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Danger, leadingIcon = Lucide.Eraser, enabled = busy == null, loading = busy == "empty")
                }
            }
            Divider()
            AdminValueRow(stringResource(Res.string.gwadmin_sessions_prune), stringResource(Res.string.gwadmin_sessions_prune_detail))
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (days in HousekeepingApi.PRUNE_DAYS) Chip(stringResource(Res.string.gwadmin_sessions_days, days), selected = state.pruneDays == days, onClick = { model.pickDays(days) })
            }
            AdminButtons {
                Button(stringResource(Res.string.gwadmin_sessions_preview), onClick = model::preview, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Search, enabled = busy == null, loading = busy == "preview")
                val preview = state.preview
                if (preview != null && (preview.matched ?: 0) > 0) {
                    val prune = stringResource(Res.string.gwadmin_sessions_prune_now, preview.matched ?: 0)
                    val ask = AdminAsk(prune, stringResource(Res.string.gwadmin_sessions_prune_confirm, preview.matched ?: 0, state.pruneDays), prune, destructive = true, run = model::prune)
                    Button(prune, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Danger, leadingIcon = Lucide.History, enabled = busy == null, loading = busy == "prune")
                }
            }
            state.preview?.let { preview ->
                AdminHint(stringResource(Res.string.gwadmin_sessions_preview_value, preview.matched ?: 0, preview.skippedOpen))
            }
        }
        Section(stringResource(Res.string.gwadmin_foreign)) {
            AdminHint(stringResource(Res.string.gwadmin_foreign_intro))
            AdminButtons {
                Button(stringResource(Res.string.gwadmin_foreign_find), onClick = model::listForeign, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Search, enabled = busy == null, loading = busy == "foreign")
            }
            val found = state.foreign
            if (found != null && found.isEmpty()) AdminHint(stringResource(Res.string.gwadmin_foreign_none))
            found?.forEach { session ->
                Divider()
                AdminItemRow(title = session.title, detail = session.excerpt.lines().firstOrNull(), icon = Lucide.MessagesSquare, extra = "${session.label} · ${stringResource(Res.string.gwadmin_foreign_turns, session.turns)}") {
                    val import = stringResource(Res.string.gwadmin_foreign_import)
                    val ask = AdminAsk(import, stringResource(Res.string.gwadmin_foreign_import_detail, session.title, session.label), import) { model.importForeign(session) }
                    IconButton(Lucide.Download, contentDescription = stringResource(Res.string.gwadmin_foreign_import_named, session.title), onClick = { confirm.ask(ask) }, enabled = busy == null)
                }
            }
        }
    }
    AdminConfirmDialog(confirm)
}
