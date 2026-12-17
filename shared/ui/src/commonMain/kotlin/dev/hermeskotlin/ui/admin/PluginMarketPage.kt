package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Puzzle
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Trash2
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.CatalogPlugin
import dev.hermeskotlin.core.admin.InstalledPlugin
import dev.hermeskotlin.core.admin.PluginAutoUpdate
import dev.hermeskotlin.core.admin.PluginChange
import dev.hermeskotlin.core.admin.PluginMarketApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.PlatformBackHandler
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

data class PluginMarketUiState(
    val installed: List<InstalledPlugin>? = null,
    val catalog: List<CatalogPlugin>? = null,
    val autoUpdate: PluginAutoUpdate? = null,
    val loadError: AdminNotice? = null,
    val loading: Boolean = false,
)

/** The agent-plugin market: what's installed (on, off, update, remove), the curated catalog, and automatic updates. */
class PluginMarketViewModel(private val api: PluginMarketApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(PluginMarketUiState())
    val state: StateFlow<PluginMarketUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = PluginMarketUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.installed(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { installed ->
            _state.update { it.copy(installed = installed, loading = false) }
            val url = gateway ?: return@load
            viewModelScope.launch {
                (api.catalog(url) as? ApiResult.Success)?.value?.let { v -> if (gateway == url) _state.update { it.copy(catalog = v) } }
                (api.autoUpdate(url) as? ApiResult.Success)?.value?.let { v -> if (gateway == url) _state.update { it.copy(autoUpdate = v) } }
            }
        }
    }

    fun install(plugin: CatalogPlugin) = change("install:${plugin.name}", plugin.label) { url -> api.install(url, plugin.name) }

    fun setEnabled(plugin: InstalledPlugin, on: Boolean) = change("enable:${plugin.name}", plugin.name) { url -> api.setEnabled(url, plugin.name, on) }

    fun update(name: String) = change("update:$name", name) { url -> api.update(url, name) }

    fun remove(plugin: InstalledPlugin) = change("remove:${plugin.name}", plugin.name) { url -> api.remove(url, plugin.name) }

    fun updateAll() = act("update-all", { url, _ -> api.updateAll(url) }) {
        notify(AdminNotice(res = Res.string.gwadmin_plugins_updated_all))
        refresh()
    }

    fun setAutoUpdate(on: Boolean) = act("auto", { url, _ -> api.setAutoUpdate(url, on) }) { auto -> _state.update { it.copy(autoUpdate = auto) } }

    /**
     * Runs a plugin change. One that needs the user to agree to new capabilities or a scan's findings changed
     * nothing; it's said so, and the change is left for the desktop's review.
     */
    private fun change(key: String, name: String, call: suspend (GatewayUrl) -> ApiResult<PluginChange>) = act(key, { url, _ -> call(url) }) { result ->
        notify(
            when {
                result.consentRequired || result.scanBlocked -> AdminNotice(res = Res.string.gwadmin_plugin_needs_review, args = listOf(name), error = true)
                result.ok -> AdminNotice(res = Res.string.gwadmin_plugin_changed, args = listOf(name))
                else -> AdminNotice(raw = result.error ?: result.message, error = true)
            },
        )
        refresh()
    }
}

@Composable
internal fun PluginMarketPage(
    gateway: GatewayUrl,
    profile: String?,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    model: PluginMarketViewModel = koinViewModel(),
    settingsModel: PluginSettingsViewModel = koinViewModel(),
) {
    LaunchedEffect(gateway, profile) {
        model.bind(gateway, profile)
        settingsModel.bind(gateway, profile)
    }
    // An installed plugin's settings form, over the list.
    var settingsFor by remember { mutableStateOf<String?>(null) }
    val settingsState by settingsModel.state.collectAsStateWithLifecycle()
    settingsFor?.let { key ->
        PlatformBackHandler(enabled = true) { settingsFor = null }
        PluginSettingsPage(settingsModel, key, onBack = { settingsFor = null })
        return
    }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    AdminScaffold(stringResource(Res.string.gwadmin_plugins), onBack, loading = state.loading, onRefresh = model::refresh) {
        val installed = state.installed
        val error = state.loadError
        if (installed == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminHint(stringResource(Res.string.gwadmin_plugins_intro))
        AdminNoticeLine(notice)
        Section(stringResource(Res.string.gwadmin_plugins_installed)) {
            state.autoUpdate?.let { auto ->
                val title = stringResource(Res.string.gwadmin_plugins_auto)
                val onDetail = stringResource(Res.string.gwadmin_plugins_auto_on_detail)
                val offDetail = stringResource(Res.string.gwadmin_plugins_auto_off_detail)
                val turnOn = stringResource(Res.string.common_turn_on)
                val turnOff = stringResource(Res.string.gwadmin_turn_off)
                SwitchRow(title, stringResource(Res.string.gwadmin_plugins_auto_detail), auto.autoApply, { on ->
                    confirm.ask(AdminAsk(title, if (on) onDetail else offDetail, if (on) turnOn else turnOff) { model.setAutoUpdate(on) })
                }, enabled = busy == null)
                Divider()
            }
            AdminButtons {
                val all = stringResource(Res.string.gwadmin_plugins_update_all)
                val ask = AdminAsk(all, stringResource(Res.string.gwadmin_plugins_update_all_detail), all, run = model::updateAll)
                Button(all, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw, enabled = busy == null, loading = busy == "update-all")
            }
            for (plugin in installed) {
                Divider()
                AdminItemRow(
                    title = plugin.name,
                    detail = plugin.removedReason?.let { stringResource(Res.string.gwadmin_plugin_removed_from_catalog, it) } ?: plugin.description,
                    icon = Lucide.Puzzle,
                    extra = listOf(plugin.version.takeIf { it.isNotBlank() }?.let { "v$it" }, plugin.source, plugin.runtimeStatus).filterNotNull().filter { it.isNotBlank() }.joinToString(" · "),
                    extraColor = if (plugin.enabled) Theme[colors][success] else null,
                ) {
                    if (settingsState.entries?.any { it.key == plugin.name || it.name == plugin.name } == true) {
                        IconButton(Lucide.SlidersHorizontal, contentDescription = stringResource(Res.string.af2_plugin_settings_named, plugin.name), onClick = { settingsFor = plugin.name })
                    }
                    if (plugin.canUpdate) {
                        val update = stringResource(Res.string.common_update)
                        val ask = AdminAsk(update, stringResource(Res.string.gwadmin_plugin_update_detail, plugin.name), update) { model.update(plugin.name) }
                        IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.gwadmin_plugin_update_named, plugin.name), onClick = { confirm.ask(ask) }, enabled = busy == null)
                    }
                    if (plugin.canRemove) {
                        val remove = stringResource(Res.string.gwadmin_plugin_remove)
                        val ask = AdminAsk(remove, stringResource(Res.string.gwadmin_plugin_remove_detail, plugin.name), stringResource(Res.string.common_remove), destructive = true) { model.remove(plugin) }
                        IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.gwadmin_plugin_remove_named, plugin.name), onClick = { confirm.ask(ask) }, enabled = busy == null)
                    }
                }
                if (plugin.source != "bundled") {
                    val title = stringResource(Res.string.gwadmin_plugin_enable, plugin.name)
                    val onDetail = stringResource(Res.string.gwadmin_plugin_enable_detail, plugin.name)
                    val offDetail = stringResource(Res.string.gwadmin_plugin_disable_detail, plugin.name)
                    val turnOn = stringResource(Res.string.common_turn_on)
                    val turnOff = stringResource(Res.string.gwadmin_turn_off)
                    SwitchRow(title, null, plugin.enabled, { on ->
                        confirm.ask(AdminAsk(title, if (on) onDetail else offDetail, if (on) turnOn else turnOff, destructive = !on) { model.setEnabled(plugin, on) })
                    }, enabled = busy == null)
                }
            }
        }
        state.catalog?.takeIf { it.isNotEmpty() }?.let { catalog ->
            Section(stringResource(Res.string.gwadmin_plugins_catalog)) {
                catalog.forEachIndexed { i, plugin ->
                    if (i > 0) Divider()
                    AdminItemRow(
                        title = plugin.label,
                        detail = plugin.description,
                        icon = Lucide.Puzzle,
                        extra = listOfNotNull(
                            plugin.tier,
                            plugin.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                            plugin.maintainer.takeIf { it.isNotBlank() },
                            stringResource(Res.string.gwadmin_mcp_installed).takeIf { plugin.installed },
                            stringResource(Res.string.gwadmin_plugin_update_available).takeIf { plugin.updateAvailable },
                        ).joinToString(" · "),
                        extraColor = when {
                            plugin.updateAvailable -> Theme[colors][warning]
                            plugin.installed -> Theme[colors][success]
                            else -> null
                        },
                    ) {
                        if (!plugin.installed) {
                            val install = stringResource(Res.string.common_install)
                            val ask = AdminAsk(
                                stringResource(Res.string.gwadmin_plugin_install_title, plugin.label),
                                plugin.capabilitySummary ?: plugin.description,
                                install,
                            ) { model.install(plugin) }
                            IconButton(Lucide.Download, contentDescription = stringResource(Res.string.gwadmin_plugin_install_named, plugin.label), onClick = { confirm.ask(ask) }, enabled = busy == null)
                        }
                        // An installed one updates from its row above: the catalog's name isn't always the plugin's.
                    }
                }
            }
        }
    }
    AdminConfirmDialog(confirm)
}
