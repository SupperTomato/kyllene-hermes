package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.LayoutTemplate
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.cron.CronBlueprint
import dev.hermeskotlin.core.cron.CronBlueprintsApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class BlueprintsUiState(val blueprints: List<CronBlueprint>? = null, val loadError: AdminNotice? = null, val loading: Boolean = false)

/** Ready-made automations to start a scheduled job from, and stopping a job's run that's going now. */
class CronBlueprintsViewModel(private val api: CronBlueprintsApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(BlueprintsUiState())
    val state: StateFlow<BlueprintsUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = BlueprintsUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.blueprints(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { list ->
            _state.update { it.copy(blueprints = list, loading = false) }
        }
    }

    /** Makes a job from [blueprint]; [onMade] runs once the gateway has it. */
    fun instantiate(blueprint: CronBlueprint, values: Map<String, String>, onMade: (CronJob) -> Unit) =
        act("make:${blueprint.key}", { url, p -> api.instantiate(url, p, blueprint.key, values) }) { job ->
            notify(AdminNotice(res = Res.string.gwadmin_blueprint_made, args = listOf(job.name.ifBlank { blueprint.title })))
            onMade(job)
        }

    /** Stops [job]'s run in progress; [onDone] runs after, whether one was running or not. */
    fun cancelRun(gateway: GatewayUrl, job: CronJob, onDone: (Boolean) -> Unit) {
        bind(gateway, job.profile)
        act("cancel:${job.id}", { url, _ -> api.cancelRun(url, job.id, job.profile) }) { result ->
            notify(AdminNotice(res = if (result.cancelled) Res.string.gwadmin_run_cancelled else Res.string.gwadmin_run_not_running))
            onDone(result.cancelled)
        }
    }
}

/** Scheduled › From a blueprint: the gateway's ready-made automations; picking one asks for its slots, then makes the job. */
@Composable
internal fun BlueprintsPage(
    gateway: GatewayUrl,
    profile: String?,
    onBack: () -> Unit,
    onMade: (CronJob) -> Unit,
    onSessionExpired: () -> Unit,
    model: CronBlueprintsViewModel = koinViewModel(),
) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    dev.hermeskotlin.ui.PlatformBackHandler(enabled = true, onBack = onBack)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val forms = rememberAdminForm()
    val make = stringResource(Res.string.gwadmin_blueprint_make)
    val timeHint = stringResource(Res.string.gwadmin_blueprint_time_hint)
    AdminScaffold(stringResource(Res.string.gwadmin_blueprints), onBack, subtitle = profile, loading = state.loading || busy != null, onRefresh = model::refresh) {
        val list = state.blueprints
        val error = state.loadError
        if (list == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminHint(stringResource(Res.string.gwadmin_blueprints_intro))
        AdminNoticeLine(notice)
        if (list.isEmpty()) AdminHint(stringResource(Res.string.gwadmin_blueprints_none))
        for ((category, group) in list.groupBy { it.category.ifBlank { "·" } }) {
            Section(category.replaceFirstChar { it.uppercase() }) {
                group.forEachIndexed { i, blueprint ->
                    if (i > 0) Divider()
                    NavRow(blueprint.title.ifBlank { blueprint.key }, blueprint.description, Lucide.LayoutTemplate, onClick = {
                        if (busy != null) return@NavRow
                        forms.open(
                            AdminForm(
                                title = blueprint.title.ifBlank { blueprint.key },
                                message = blueprint.description,
                                fields = blueprint.fields.map { f ->
                                    AdminField(
                                        key = f.name,
                                        label = f.label.ifBlank { f.name },
                                        initial = f.defaultText,
                                        required = !f.optional && f.defaultText.isBlank() && !f.isChoice,
                                        placeholder = if (f.type == "time") "08:00" else null,
                                        supporting = listOfNotNull(f.help, timeHint.takeIf { f.type == "time" }).joinToString(" ").ifBlank { null },
                                        options = f.options,
                                    )
                                },
                                confirm = make,
                            ) { values -> model.instantiate(blueprint, values, onMade) },
                        )
                    })
                }
            }
        }
    }
    AdminFormDialog(forms.form, forms::dismiss)
}
