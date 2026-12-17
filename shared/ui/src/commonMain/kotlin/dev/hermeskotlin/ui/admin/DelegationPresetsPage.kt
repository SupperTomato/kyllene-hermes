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

data class PresetsUiState(val presets: DelegationPresets? = null, val loading: Boolean = false, val loadError: AdminNotice? = null)

/** The advanced-delegation plugin's route presets: switch, save the current setup, rename, delete. */
class DelegationPresetsViewModel(private val api: DelegationPresetsApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(PresetsUiState())
    val state: StateFlow<PresetsUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = PresetsUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.list(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { presets ->
            _state.update { it.copy(presets = presets, loading = false) }
        }
    }

    private fun changed(presets: DelegationPresets, notice: AdminNotice) {
        _state.update { it.copy(presets = presets) }
        notify(notice)
    }

    fun use(name: String) = act("use:$name", { url, p -> api.use(url, p, name) }) { changed(it, AdminNotice(res = Res.string.gwa3_presets_used, args = listOf(name))) }

    fun save(name: String) {
        val overwrite = _state.value.presets?.names?.contains(name.trim()) == true
        act("save", { url, p -> api.save(url, p, name, overwrite) }) { changed(it, AdminNotice(res = Res.string.gwa3_presets_saved, args = listOf(name.trim()))) }
    }

    fun rename(name: String, newName: String) = act("rename:$name", { url, p -> api.rename(url, p, name, newName) }) {
        changed(it, AdminNotice(res = Res.string.gwa3_presets_renamed, args = listOf(newName.trim())))
    }

    fun delete(name: String) = act("delete:$name", { url, p -> api.delete(url, p, name) }) { changed(it, AdminNotice(res = Res.string.gwa3_presets_deleted, args = listOf(name))) }
}

@Composable
internal fun DelegationPresetsPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: DelegationPresetsViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    AdminScaffold(stringResource(Res.string.gwa3_presets), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val presets = state.presets
        val error = state.loadError
        if (presets == null) {
            if (error != null) AdminLoadError(error.takeUnless { it.res == Res.string.gwadmin_not_on_gateway } ?: AdminNotice(res = Res.string.gwa3_presets_missing, error = true), model::refresh)
            else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        AdminHint(stringResource(Res.string.gwa3_presets_intro))
        Section(stringResource(Res.string.gwa3_presets)) {
            if (presets.names.isEmpty()) AdminHint(stringResource(Res.string.gwa3_presets_none))
            presets.names.forEachIndexed { i, name ->
                if (i > 0) Divider()
                val active = name == presets.active
                AdminItemRow(
                    title = name,
                    icon = Lucide.Route,
                    extra = if (active) stringResource(Res.string.gwa3_presets_active) else null,
                    extraColor = Theme[colors][success],
                ) {
                    if (active) {
                        IconButton(Lucide.Check, contentDescription = stringResource(Res.string.gwa3_presets_active), onClick = {}, enabled = false)
                    } else {
                        val use = stringResource(Res.string.gwa3_presets_use)
                        val ask = AdminAsk(stringResource(Res.string.gwa3_presets_use_title, name), stringResource(Res.string.gwa3_presets_use_detail, name), use) { model.use(name) }
                        IconButton(Lucide.Play, contentDescription = stringResource(Res.string.gwa3_presets_use_title, name), onClick = { confirm.ask(ask) }, enabled = busy == null)
                    }
                    val rename = stringResource(Res.string.gwa3_rename)
                    val form = AdminForm(rename, null, listOf(AdminField("name", stringResource(Res.string.gwa3_presets_name), initial = name)), rename) { v -> model.rename(name, v["name"].orEmpty()) }
                    IconButton(Lucide.Pencil, contentDescription = "$rename $name", onClick = { forms.open(form) }, enabled = busy == null)
                    val ask = AdminAsk(stringResource(Res.string.gwa3_presets_delete_title, name), stringResource(Res.string.gwa3_presets_delete_detail, name), stringResource(Res.string.gwa3_delete), destructive = true) { model.delete(name) }
                    IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.gwa3_presets_delete_title, name), onClick = { confirm.ask(ask) }, enabled = busy == null)
                }
            }
            AdminButtons {
                val save = stringResource(Res.string.gwa3_presets_save)
                val form = AdminForm(
                    save,
                    stringResource(Res.string.gwa3_presets_save_detail),
                    listOf(AdminField("name", stringResource(Res.string.gwa3_presets_name), initial = presets.active.orEmpty(), supporting = stringResource(Res.string.gwa3_presets_overwrite_hint))),
                    save,
                ) { v -> model.save(v["name"].orEmpty()) }
                Button(save, onClick = { forms.open(form) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Save, enabled = busy == null, loading = busy == "save")
            }
        }
    }
    AdminConfirmDialog(confirm)
    AdminFormDialog(forms.form, forms::dismiss)
}
