package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.LogIn
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import dev.hermeskotlin.core.admin.McpAdminApi
import dev.hermeskotlin.core.admin.McpCatalogEntry
import dev.hermeskotlin.core.admin.McpOAuthFlow
import dev.hermeskotlin.core.admin.McpServerDraft
import dev.hermeskotlin.core.admin.McpServerInfo
import dev.hermeskotlin.core.admin.McpToolInfo
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.ActionRow
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** The tools of one server, read by connecting to it, and which the user leaves out. */
data class McpToolsPick(val server: String, val tools: List<McpToolInfo>, val excluded: Set<String>, val includeMode: Boolean = false)

data class McpUiState(
    val servers: List<McpServerInfo>? = null,
    val catalog: List<McpCatalogEntry> = emptyList(),
    val loadError: AdminNotice? = null,
    val loading: Boolean = false,
    val flow: McpOAuthFlow? = null,
    val tools: McpToolsPick? = null,
)

/** Adding and removing MCP servers, the catalog, browser sign-in, and which of a server's tools the agent gets. */
class McpViewModel(private val api: McpAdminApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(McpUiState())
    val state: StateFlow<McpUiState> = _state.asStateFlow()
    private var poller: Job? = null

    override fun reset() {
        poller?.cancel()
        _state.value = McpUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.servers(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { servers ->
            _state.update { it.copy(servers = servers, loading = false) }
            val url = gateway ?: return@load
            val p = profile
            viewModelScope.launch {
                (api.catalog(url, p) as? ApiResult.Success)?.value?.let { entries -> if (gateway == url) _state.update { it.copy(catalog = entries) } }
            }
        }
    }

    fun add(draft: McpServerDraft) = act("add", { url, p -> api.add(url, p, draft) }) { server ->
        notify(AdminNotice(res = Res.string.gwadmin_mcp_added, args = listOf(server.name.ifBlank { draft.name })))
        refresh()
        // A remote server set to sign in with OAuth goes straight on to its sign-in.
        if (draft.auth == "oauth") signIn(draft.name)
    }

    fun remove(name: String) = act("remove:$name", { url, p -> api.remove(url, p, name) }) {
        notify(AdminNotice(res = Res.string.gwadmin_mcp_removed, args = listOf(name)))
        refresh()
    }

    fun install(entry: McpCatalogEntry, env: Map<String, String>) = act("install:${entry.name}", { url, p -> api.installFromCatalog(url, p, entry.name, env) }) {
        notify(AdminNotice(res = Res.string.gwadmin_mcp_added, args = listOf(entry.name)))
        refresh()
    }

    /** Connects to the server and lists its tools, to pick from. */
    fun pickTools(server: McpServerInfo) = act("tools:${server.name}", { url, p -> api.probe(url, p, server.name) }) { probe ->
        if (!probe.ok) {
            notify(AdminNotice(raw = probe.error ?: "", res = Res.string.gwadmin_mcp_probe_failed.takeIf { probe.error.isNullOrBlank() }, error = true))
        } else {
            val included = server.includedTools
            val excluded = if (included != null) probe.tools.map { it.name }.filterNot { it in included }.toSet() else server.excludedTools
            _state.update { it.copy(tools = McpToolsPick(server.name, probe.tools, excluded, includeMode = !included.isNullOrEmpty())) }
        }
    }

    /** Saves the tools switched off; [asInclude] writes the ones left on as an include list instead. */
    fun saveTools(excluded: Set<String>, asInclude: Boolean = false) {
        val pick = _state.value.tools ?: return
        val include = if (asInclude) pick.tools.map { it.name }.filterNot { it in excluded }.toSet() else null
        act("save-tools", { url, p -> if (include != null) api.setToolsFilter(url, p, pick.server, include, emptySet()) else api.setExcludedTools(url, p, pick.server, excluded) }) {
            _state.update { it.copy(tools = null) }
            notify(AdminNotice(res = Res.string.gwadmin_mcp_tools_saved, args = listOf(pick.server)))
            refresh()
        }
    }

    fun closeTools() = _state.update { it.copy(tools = null) }

    fun signIn(name: String) = act("auth:$name", { url, p -> api.startOAuth(url, p, name) }) { flow ->
        _state.update { it.copy(flow = flow) }
        if (flow.status == "error") {
            notify(AdminNotice(raw = flow.error, error = true))
            _state.update { it.copy(flow = null) }
        } else {
            pollFlow()
        }
    }

    fun cancelSignIn() {
        val flow = _state.value.flow ?: return
        poller?.cancel()
        _state.update { it.copy(flow = null) }
        val url = gateway ?: return
        val p = profile
        viewModelScope.launch { api.cancelOAuth(url, p, flow.flowId) }
    }

    private fun pollFlow() {
        val url = gateway ?: return
        val p = profile
        poller?.cancel()
        poller = viewModelScope.launch {
            repeat(MAX_POLLS) {
                delay(POLL_MS)
                val flow = _state.value.flow ?: return@launch
                val read = api.oauthFlow(url, p, flow.flowId)
                if (gateway != url) return@launch
                when (read) {
                    is ApiResult.Success -> {
                        val next = read.value
                        _state.update { it.copy(flow = next) }
                        if (next.done) {
                            _state.update { it.copy(flow = null) }
                            notify(
                                if (next.status == "approved") AdminNotice(res = Res.string.gwadmin_mcp_signed_in, args = listOf(next.serverName))
                                else AdminNotice(raw = next.error, error = true),
                            )
                            refresh()
                            return@launch
                        }
                    }
                    is ApiResult.Unavailable -> Unit
                    else -> {
                        _state.update { it.copy(flow = null) }
                        failure(read)?.let(::notify)
                        return@launch
                    }
                }
            }
            cancelSignIn()
            notify(AdminNotice(res = Res.string.gwadmin_oauth_timed_out, error = true))
        }
    }

    companion object {
        private const val POLL_MS = 2_000L

        /** The gateway gives a sign-in five minutes. */
        private const val MAX_POLLS = 160
    }
}

@Composable
internal fun McpPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: McpViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    val uri = LocalUriHandler.current
    val addForm = mcpAddForm(model::add)
    val installTitle = stringResource(Res.string.gwadmin_mcp_install)
    val installDetail = stringResource(Res.string.gwadmin_mcp_install_detail)
    AdminScaffold(stringResource(Res.string.gwadmin_mcp), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val servers = state.servers
        val error = state.loadError
        if (servers == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminHint(stringResource(Res.string.gwadmin_mcp_intro))
        AdminNoticeLine(notice)
        state.flow?.let { flow ->
            Section(stringResource(Res.string.gwadmin_oauth_signing_in, flow.serverName)) {
                AdminHint(stringResource(Res.string.gwadmin_mcp_oauth_hint))
                AdminButtons {
                    flow.authorizationUrl?.let { page -> Button(stringResource(Res.string.gwadmin_oauth_open), onClick = { runCatching { uri.openUri(page) } }, size = ButtonSize.Small, leadingIcon = Lucide.ExternalLink) }
                    Button(stringResource(Res.string.common_cancel), onClick = model::cancelSignIn, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.X)
                }
            }
        }
        state.tools?.let { pick ->
            val saveTitle = stringResource(Res.string.gwadmin_mcp_tools_save)
            val saveDetail = stringResource(Res.string.gwadmin_mcp_tools_save_detail, pick.server)
            val save = stringResource(Res.string.app_save)
            ToolsSection(pick, busy, onSave = { excluded, asInclude -> confirm.ask(AdminAsk(saveTitle, saveDetail, save) { model.saveTools(excluded, asInclude) }) }, onClose = model::closeTools)
        }
        Section(stringResource(Res.string.gwadmin_mcp_servers)) {
            ActionRow(stringResource(Res.string.gwadmin_mcp_add), Lucide.Plus) { forms.open(addForm) }
            for (server in servers) {
                Divider()
                AdminItemRow(
                    title = server.name,
                    detail = server.target,
                    icon = Lucide.Plug,
                    extra = listOfNotNull(
                        server.transport,
                        server.auth,
                        stringResource(Res.string.gwadmin_mcp_off).takeIf { !server.enabled },
                        server.plugin?.let { stringResource(Res.string.gwadmin_mcp_from_plugin, it) },
                        server.excludedTools.size.takeIf { it > 0 }?.let { stringResource(Res.string.gwadmin_mcp_tools_hidden, it) },
                    ).joinToString(" · "),
                ) {
                    IconButton(Lucide.ListChecks, contentDescription = stringResource(Res.string.gwadmin_mcp_tools, server.name), onClick = { model.pickTools(server) }, enabled = busy == null)
                    if (server.remote && server.auth != "header" && !server.fromPlugin) {
                        IconButton(Lucide.LogIn, contentDescription = stringResource(Res.string.gwadmin_oauth_sign_in, server.name), onClick = { model.signIn(server.name) }, enabled = busy == null && state.flow == null)
                    }
                    if (!server.fromPlugin) {
                        val remove = stringResource(Res.string.gwadmin_mcp_remove)
                        val ask = AdminAsk(remove, stringResource(Res.string.gwadmin_mcp_remove_detail, server.name), stringResource(Res.string.common_remove), destructive = true) { model.remove(server.name) }
                        IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.gwadmin_mcp_remove_named, server.name), onClick = { confirm.ask(ask) }, enabled = busy == null)
                    }
                }
            }
        }
        dev.hermeskotlin.ui.skilltools.McpImportSection(gateway, profile, onAdded = model::refresh)
        if (state.catalog.isNotEmpty()) {
            Section(stringResource(Res.string.gwadmin_mcp_catalog)) {
                state.catalog.forEachIndexed { i, entry ->
                    if (i > 0) Divider()
                    AdminItemRow(
                        title = entry.name,
                        detail = entry.description,
                        icon = Lucide.Plug,
                        extra = if (entry.installed) stringResource(Res.string.gwadmin_mcp_installed) else entry.requiredEnv.joinToString(", ") { it.name }.takeIf { it.isNotBlank() },
                    ) {
                        if (!entry.installed) {
                            IconButton(Lucide.Download, contentDescription = stringResource(Res.string.gwadmin_mcp_install_named, entry.name), enabled = busy == null, onClick = {
                                forms.open(
                                    AdminForm(
                                        title = "$installTitle · ${entry.name}",
                                        message = installDetail,
                                        fields = entry.requiredEnv.map { env -> AdminField(env.name, env.prompt.ifBlank { env.name }, password = true, required = env.required) },
                                        confirm = installTitle,
                                    ) { values -> model.install(entry, values.filterValues { it.isNotBlank() }) },
                                )
                            })
                        }
                    }
                }
            }
        }
    }
    AdminFormDialog(forms.form, forms::dismiss)
    AdminConfirmDialog(confirm)
}

/** The tools of a server with a switch each; Save writes which are left out. */
@Composable
private fun ToolsSection(pick: McpToolsPick, busy: String?, onSave: (Set<String>, Boolean) -> Unit, onClose: () -> Unit) {
    val excluded = remember(pick) { mutableStateMapOf<String, Boolean>().apply { pick.excluded.forEach { put(it, true) } } }
    val asInclude = remember(pick) { androidx.compose.runtime.mutableStateOf(pick.includeMode) }
    Section(stringResource(Res.string.gwadmin_mcp_tools, pick.server)) {
        if (pick.tools.isNotEmpty()) dev.hermeskotlin.ui.skilltools.McpFilterModeRow(asInclude.value) { asInclude.value = it }
        if (pick.tools.isEmpty()) AdminHint(stringResource(Res.string.gwadmin_mcp_no_tools))
        pick.tools.forEachIndexed { i, tool ->
            if (i > 0) Divider()
            SwitchRow(tool.name, tool.description.lines().firstOrNull(), checked = excluded[tool.name] != true, onCheckedChange = { on -> excluded[tool.name] = !on })
        }
        AdminButtons {
            Button(stringResource(Res.string.common_cancel), onClick = onClose, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.app_save), onClick = { onSave(excluded.filterValues { it }.keys.toSet(), asInclude.value) }, size = ButtonSize.Small, enabled = busy == null, loading = busy == "save-tools")
        }
    }
}

/** The Add server form: a URL for a remote server, or a command to start; env lines and how it signs in. */
@Composable
private fun mcpAddForm(onAdd: (McpServerDraft) -> Unit): AdminForm {
    val none = stringResource(Res.string.gwadmin_mcp_auth_none)
    val oauth = stringResource(Res.string.gwadmin_mcp_auth_oauth)
    val header = stringResource(Res.string.gwadmin_mcp_auth_header)
    return AdminForm(
        title = stringResource(Res.string.gwadmin_mcp_add),
        message = stringResource(Res.string.gwadmin_mcp_add_detail),
        fields = listOf(
            AdminField("name", stringResource(Res.string.gwadmin_field_name), placeholder = "github"),
            AdminField("url", stringResource(Res.string.gwadmin_mcp_url), placeholder = "https://mcp.example.com/mcp", required = false),
            AdminField("command", stringResource(Res.string.gwadmin_mcp_command), placeholder = "npx -y @scope/server", required = false),
            AdminField("env", stringResource(Res.string.gwadmin_mcp_env), placeholder = "API_KEY=…", required = false, multiline = true, password = false),
            AdminField("auth", stringResource(Res.string.gwadmin_mcp_auth), options = listOf(none, oauth, header)),
            AdminField("token", stringResource(Res.string.gwadmin_mcp_token), password = true, required = false, supporting = stringResource(Res.string.gwadmin_mcp_token_hint)),
        ),
        confirm = stringResource(Res.string.gwadmin_mcp_add_confirm),
    ) { v ->
        val words = McpAdminApi.splitCommand(v["command"].orEmpty())
        val url = v["url"].orEmpty().takeIf { it.isNotBlank() }
        onAdd(
            McpServerDraft(
                name = v["name"].orEmpty(),
                url = url,
                command = words.firstOrNull().takeIf { url == null },
                args = if (url == null) words.drop(1) else emptyList(),
                env = McpAdminApi.parseEnvLines(v["env"].orEmpty()),
                auth = when (v["auth"]) {
                    oauth -> "oauth"
                    header -> "header"
                    else -> null
                }.takeIf { url != null },
                bearerToken = v["token"].takeIf { v["auth"] == header && url != null },
            ),
        )
    }
}
