package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Eraser
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.MemoryAdminApi
import dev.hermeskotlin.core.admin.MemoryProvider
import dev.hermeskotlin.core.admin.MemoryProviderConfig
import dev.hermeskotlin.core.admin.MemoryStatus
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class MemoryUiState(
    val status: MemoryStatus? = null,
    val loadError: AdminNotice? = null,
    val loading: Boolean = false,
    /** A provider's settings, read to edit them. */
    val config: MemoryProviderConfig? = null,
)

/** The profile's memory provider: switch it, set it up, edit its settings, or erase the built-in memory. */
class MemoryViewModel(private val api: MemoryAdminApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(MemoryUiState())
    val state: StateFlow<MemoryUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = MemoryUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.status(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { status ->
            _state.update { it.copy(status = status, loading = false) }
        }
    }

    fun use(provider: String) = act("use:$provider", { url, p -> api.setProvider(url, p, provider) }) {
        notify(AdminNotice(res = Res.string.gwadmin_memory_switched, args = listOf(provider.ifBlank { "built-in" })))
        refresh()
    }

    fun setUp(provider: String) = act("setup:$provider", { url, p -> api.setUp(url, p, provider) }) {
        notify(AdminNotice(res = Res.string.gwadmin_memory_setup_done, args = listOf(provider)))
        refresh()
    }

    fun openConfig(provider: String) = act("config:$provider", { url, p -> api.config(url, p, provider) }) { config ->
        _state.update { it.copy(config = config.copy(name = config.name.ifBlank { provider })) }
    }

    fun closeConfig() = _state.update { it.copy(config = null) }

    /** Saves typed values (a blank secret keeps the stored one) and makes the provider the active one. */
    fun saveConfig(config: MemoryProviderConfig, values: Map<String, String>) {
        val secrets = config.fields.filter { it.secret }.map { it.key }.toSet()
        val sent = values.filter { (k, v) -> k !in secrets || v.isNotBlank() }
        act("save-config", { url, p -> api.saveConfig(url, p, config.name, sent) }) {
            _state.update { it.copy(config = null) }
            notify(AdminNotice(res = Res.string.gwadmin_memory_saved, args = listOf(config.label.ifBlank { config.name })))
            refresh()
        }
    }

    fun eraseBuiltin(target: String) = act("reset", { url, p -> api.reset(url, p, target) }) {
        notify(AdminNotice(res = Res.string.gwadmin_memory_reset_done))
        refresh()
    }
}

@Composable
internal fun MemoryPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: MemoryViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    // Staged memory and skill writes waiting for a yes (memorybots/PendingWritesPage.kt); the sizes are read again after.
    var waitingOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (waitingOpen) {
        dev.hermeskotlin.ui.memorybots.PendingWritesPage(gateway, profile, onBack = { waitingOpen = false; model.refresh() }, onSessionExpired = onSessionExpired)
        return
    }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    val keepSecret = stringResource(Res.string.gwadmin_memory_secret_keep)
    val save = stringResource(Res.string.app_save)
    // A provider's settings as a form once they're read; a secret starts blank and stays as it is unless typed.
    LaunchedEffect(state.config) {
        val config = state.config ?: return@LaunchedEffect
        forms.open(
            AdminForm(
                title = config.label.ifBlank { config.name },
                message = null,
                fields = config.fields.map { f ->
                    AdminField(
                        key = f.key,
                        label = f.label.ifBlank { f.key },
                        placeholder = f.placeholder.takeIf { it.isNotBlank() },
                        initial = if (f.secret) "" else f.text,
                        password = f.secret,
                        required = f.required && !(f.secret && f.isSet),
                        supporting = listOfNotNull(f.description.takeIf { it.isNotBlank() }, keepSecret.takeIf { f.secret && f.isSet }).joinToString(" "),
                        options = f.options.map { it.value }.ifEmpty { if (f.kind == "boolean") listOf("true", "false") else emptyList() },
                    )
                },
                confirm = save,
            ) { values -> model.saveConfig(config, values) },
        )
    }
    AdminScaffold(stringResource(Res.string.gwadmin_memory_title), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val status = state.status
        val error = state.loadError
        if (status == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        Section(stringResource(Res.string.gwadmin_memory_providers)) {
            AdminItemRow(
                title = stringResource(Res.string.gwadmin_memory_builtin),
                detail = stringResource(Res.string.gwadmin_memory_builtin_detail),
                icon = Lucide.Brain,
                extra = stringResource(Res.string.gwadmin_memory_active).takeIf { status.active.isBlank() },
                extraColor = Theme[colors][success],
            ) {
                if (status.active.isNotBlank()) {
                    val use = stringResource(Res.string.gwadmin_memory_use)
                    val ask = AdminAsk(use, stringResource(Res.string.gwadmin_memory_use_detail, stringResource(Res.string.gwadmin_memory_builtin)), use) { model.use("") }
                    IconButton(Lucide.Check, contentDescription = use, onClick = { confirm.ask(ask) }, enabled = busy == null)
                }
            }
            for (provider in status.providers) {
                Divider()
                ProviderRow(provider, active = provider.name == status.active, busy = busy, confirm = confirm, model = model)
            }
        }
        // The waiting-for-you row, fill gauges, learning switches and a scoped reset (memorybots/MemoryLearningSections.kt).
        dev.hermeskotlin.ui.memorybots.MemoryBotsMemorySections(gateway, profile, status, resetting = busy == "reset", onReset = model::eraseBuiltin, onOpenWaiting = { waitingOpen = true })
        // Search what the bots remember about one topic and forget the ticked entries (agents4/ForgetTopicPage.kt).
        dev.hermeskotlin.ui.agents4.ForgetTopicEntry(gateway, profile)
    }
    AdminFormDialog(forms.form) {
        forms.dismiss()
        model.closeConfig()
    }
    AdminConfirmDialog(confirm)
}

@Composable
private fun ProviderRow(provider: MemoryProvider, active: Boolean, busy: String?, confirm: AdminConfirmState, model: MemoryViewModel) {
    AdminItemRow(
        title = provider.name,
        detail = provider.description,
        icon = Lucide.Brain,
        extra = if (active) stringResource(Res.string.gwadmin_memory_active) else provider.status.replace('_', ' '),
        extraColor = if (active) Theme[colors][success] else null,
    ) {
        IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.gwadmin_memory_settings, provider.name), onClick = { model.openConfig(provider.name) }, enabled = busy == null)
        if (!provider.available && provider.status != "missing") {
            val setUp = stringResource(Res.string.gwadmin_memory_setup)
            val ask = AdminAsk(setUp, stringResource(Res.string.gwadmin_memory_setup_detail, provider.name), setUp) { model.setUp(provider.name) }
            IconButton(Lucide.Download, contentDescription = stringResource(Res.string.gwadmin_memory_setup_named, provider.name), onClick = { confirm.ask(ask) }, enabled = busy == null)
        }
        if (!active && provider.status == "ready") {
            val use = stringResource(Res.string.gwadmin_memory_use)
            val ask = AdminAsk(use, stringResource(Res.string.gwadmin_memory_use_detail, provider.name), use) { model.use(provider.name) }
            IconButton(Lucide.Check, contentDescription = stringResource(Res.string.gwadmin_memory_use_named, provider.name), onClick = { confirm.ask(ask) }, enabled = busy == null)
        }
    }
}
