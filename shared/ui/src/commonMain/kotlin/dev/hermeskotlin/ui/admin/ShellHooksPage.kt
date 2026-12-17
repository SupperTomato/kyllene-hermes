package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Anchor
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.Checkpoints
import dev.hermeskotlin.core.admin.MaintenanceApi
import dev.hermeskotlin.core.admin.ShellHook
import dev.hermeskotlin.core.admin.ShellHooks
import dev.hermeskotlin.core.admin.ShellHooksApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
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

data class ShellHooksUiState(
    val hooks: ShellHooks? = null,
    val checkpoints: Checkpoints? = null,
    val loading: Boolean = false,
    val loadError: AdminNotice? = null,
    /** The checkpoint prune this page started, followed until it ends. */
    val prune: FollowedAction? = null,
)

/** The profile's shell hooks (list, add, remove) and its `/rollback` checkpoints (size, prune). */
class ShellHooksViewModel(private val api: ShellHooksApi, private val maintenance: MaintenanceApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(ShellHooksUiState())
    val state: StateFlow<ShellHooksUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = ShellHooksUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.list(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { hooks ->
            _state.update { it.copy(hooks = hooks, loading = false) }
            readCheckpoints()
        }
    }

    private fun readCheckpoints() {
        val url = gateway ?: return
        val p = profile
        viewModelScope.launch {
            (api.checkpoints(url, p) as? ApiResult.Success)?.value?.let { cp -> if (gateway == url && profile == p) _state.update { it.copy(checkpoints = cp) } }
        }
    }

    fun add(event: String, command: String, matcher: String, timeout: String) {
        val seconds = timeout.trim().takeIf { it.isNotEmpty() }?.let { it.toIntOrNull() ?: return notify(AdminNotice(res = Res.string.gwa3_hooks_timeout_invalid, error = true)) }
        act("add", { url, p -> api.add(url, p, event, command, matcher, seconds) }) {
            notify(AdminNotice(res = Res.string.gwa3_hooks_added, args = listOf(event)))
            refresh()
        }
    }

    fun remove(hook: ShellHook) = act("remove:${hook.event}:${hook.command}", { url, p -> api.remove(url, p, hook.event, hook.command) }) {
        notify(AdminNotice(res = Res.string.gwa3_hooks_removed, args = listOf(hook.event)))
        refresh()
    }

    fun prune() {
        if (_state.value.prune?.running == true) return
        act("prune", { url, p -> maintenance.pruneCheckpoints(url, p) }) { started ->
            if (!started.ok || started.name.isBlank()) {
                notify(AdminNotice(raw = started.message ?: started.error, res = if (started.message == null && started.error == null) Res.string.gwadmin_action_unnamed else null, error = true))
                return@act
            }
            _state.update { it.copy(prune = FollowedAction(started.name, started.actionId)) }
            follow(started.name, started.actionId)
        }
    }

    private fun follow(name: String, actionId: String?) {
        val url = gateway ?: return
        val p = profile
        viewModelScope.launch {
            followAdminAction(
                read = { maintenance.actionStatus(url, name, p, actionId = actionId) },
                stillBound = { gateway == url && profile == p },
                onStatus = { status -> _state.update { it.copy(prune = it.prune?.copy(status = status)) } },
                onLost = { _state.update { it.copy(prune = it.prune?.copy(lostTrack = true)) } },
                onFailure = { failure(it)?.let(::notify) },
            )
            if (_state.value.prune?.status?.running == false) readCheckpoints()
        }
    }
}

@Composable
internal fun ShellHooksPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: ShellHooksViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    AdminScaffold(stringResource(Res.string.gwa3_hooks), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val hooks = state.hooks
        val error = state.loadError
        if (hooks == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        AdminHint(stringResource(Res.string.gwa3_hooks_intro))
        Section(stringResource(Res.string.gwa3_hooks)) {
            if (hooks.hooks.isEmpty()) AdminHint(stringResource(Res.string.gwa3_hooks_none))
            hooks.hooks.forEachIndexed { i, hook ->
                if (i > 0) Divider()
                val facts = listOfNotNull(
                    hook.matcher?.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.gwa3_hooks_matcher_value, it) },
                    hook.timeout?.let { stringResource(Res.string.gwa3_hooks_timeout_value, it) },
                    if (hook.allowed) stringResource(Res.string.gwa3_hooks_allowed) else stringResource(Res.string.gwa3_hooks_not_allowed),
                    if (!hook.executable) stringResource(Res.string.gwa3_hooks_not_executable) else null,
                ).joinToString(" · ")
                AdminItemRow(
                    title = hook.event,
                    detail = hook.command,
                    icon = Lucide.Anchor,
                    extra = facts,
                    extraColor = if (!hook.allowed || !hook.executable) Theme[colors][warning] else null,
                ) {
                    val title = stringResource(Res.string.gwa3_hooks_remove_title, hook.event)
                    val ask = AdminAsk(title, stringResource(Res.string.gwa3_hooks_remove_detail, hook.command), stringResource(Res.string.gwa3_delete), destructive = true) { model.remove(hook) }
                    IconButton(Lucide.Trash2, contentDescription = title, onClick = { confirm.ask(ask) }, enabled = busy == null)
                }
            }
            AdminButtons {
                val add = stringResource(Res.string.gwa3_hooks_add)
                val events = hooks.validEvents.ifEmpty { listOf("on_session_end") }
                val form = AdminForm(
                    title = add,
                    message = stringResource(Res.string.gwa3_hooks_add_detail),
                    fields = listOf(
                        AdminField("event", stringResource(Res.string.gwa3_hooks_event), options = events, initial = events.first()),
                        AdminField("command", stringResource(Res.string.gwa3_hooks_command), placeholder = "~/.hermes/hooks/notify.sh"),
                        AdminField("matcher", stringResource(Res.string.gwa3_hooks_matcher), required = false, supporting = stringResource(Res.string.gwa3_hooks_matcher_hint)),
                        AdminField("timeout", stringResource(Res.string.gwa3_hooks_timeout), required = false, placeholder = "60"),
                    ),
                    confirm = add,
                ) { v -> model.add(v["event"].orEmpty(), v["command"].orEmpty(), v["matcher"].orEmpty(), v["timeout"].orEmpty()) }
                Button(add, onClick = { forms.open(form) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Plus, enabled = busy == null, loading = busy == "add")
            }
        }
        Section(stringResource(Res.string.gwa3_checkpoints)) {
            val cp = state.checkpoints
            AdminValueRow(
                stringResource(Res.string.gwa3_checkpoints),
                cp?.let { stringResource(Res.string.gwa3_checkpoints_value, it.sessions.size, bytesText(it.totalBytes)) } ?: "…",
            )
            AdminHint(stringResource(Res.string.gwa3_checkpoints_hint))
            AdminButtons {
                val prune = stringResource(Res.string.gwa3_checkpoints_prune)
                val ask = AdminAsk(prune, stringResource(Res.string.gwa3_checkpoints_prune_detail), prune, destructive = true, run = model::prune)
                Button(prune, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Danger, leadingIcon = Lucide.History, enabled = busy == null && state.prune?.running != true, loading = busy == "prune")
            }
        }
        state.prune?.let { FollowedActionSection(it) }
    }
    AdminConfirmDialog(confirm)
    AdminFormDialog(forms.form, forms::dismiss)
}
