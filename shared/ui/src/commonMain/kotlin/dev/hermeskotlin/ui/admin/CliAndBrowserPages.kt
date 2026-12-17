package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Chrome
import com.composables.icons.lucide.CornerDownLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Unplug
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.BrowserCdpApi
import dev.hermeskotlin.core.admin.BrowserCdpState
import dev.hermeskotlin.core.admin.CliExecApi
import dev.hermeskotlin.core.admin.CliExecResult
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** One command run from the CLI page and what it printed. */
data class CliRun(val line: String, val result: CliExecResult)

data class CliUiState(val runs: List<CliRun> = emptyList())

/** `hermes <args>` on the gateway's machine, one at a time, each asked for first; the last few kept on the page. */
class CliViewModel(private val api: CliExecApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(CliUiState())
    val state: StateFlow<CliUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = CliUiState()
    }

    override fun refresh() = Unit

    fun run(line: String) {
        val argv = CliExecApi.argv(line)
        if (argv.isEmpty()) return
        val shown = (listOf("hermes") + argv).joinToString(" ")
        actRpc("run", { url, p -> api.run(url, p, argv) }) { result ->
            _state.update { it.copy(runs = (it.runs + CliRun(shown, result)).takeLast(KEEP)) }
            if (result.blocked) notify(AdminNotice(raw = result.hint, error = true))
        }
    }

    fun clear() = _state.update { it.copy(runs = emptyList()) }

    companion object {
        private const val KEEP = 10
    }
}

@Composable
internal fun CliPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: CliViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val input = rememberTextFieldState()
    val runTitle = stringResource(Res.string.gwa3_cli_run_title)
    val runWord = stringResource(Res.string.gwa3_run)
    val askTemplate = stringResource(Res.string.gwa3_cli_run_detail, "\u0000")
    val submit = {
        val argv = CliExecApi.argv(input.text.toString())
        if (argv.isNotEmpty() && busy == null) {
            val line = (listOf("hermes") + argv).joinToString(" ")
            val typed = input.text.toString()
            confirm.ask(AdminAsk(runTitle, askTemplate.replace("\u0000", line), runWord) { model.run(typed) })
        }
    }
    AdminScaffold(stringResource(Res.string.gwa3_cli), onBack, subtitle = profile) {
        AdminHint(stringResource(Res.string.gwa3_cli_intro))
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                state = input,
                modifier = Modifier.weight(1f),
                placeholder = "hermes status",
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
                onKeyboardAction = { submit() },
            )
            if (busy == "run") Spinner() else IconButton(Lucide.CornerDownLeft, contentDescription = runWord, onClick = submit, enabled = busy == null)
        }
        AdminNoticeLine(notice)
        state.runs.asReversed().forEach { run ->
            Section(run.line) {
                AdminValueRow(
                    stringResource(Res.string.gwa3_cli_exit),
                    if (run.result.blocked) stringResource(Res.string.gwa3_cli_blocked) else run.result.code.toString(),
                    valueColor = if (!run.result.blocked && run.result.code == 0) Theme[colors][success] else Theme[colors][danger],
                )
                Divider()
                AdminOutput((run.result.hint ?: run.result.output).lines().takeLast(400))
            }
        }
        if (state.runs.isNotEmpty()) {
            AdminButtons { Button(stringResource(Res.string.gwa3_clear), onClick = model::clear, size = ButtonSize.Small, variant = ButtonVariant.Ghost) }
        }
    }
    AdminConfirmDialog(confirm)
}

data class BrowserUiState(val cdp: BrowserCdpState? = null, val loading: Boolean = false, val loadError: AdminNotice? = null)

/** Whether the agent's browser is attached to a Chrome over CDP; attach to an endpoint or let it go. */
class BrowserCdpViewModel(private val api: BrowserCdpApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(BrowserUiState())
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = BrowserUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> rpc { api.status(url, p) } }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { cdp ->
            _state.update { it.copy(cdp = cdp, loading = false) }
        }
    }

    fun connect(endpoint: String) {
        if (!BrowserCdpApi.plausibleEndpoint(endpoint)) {
            notify(AdminNotice(res = Res.string.gwa3_browser_bad_url, error = true))
            return
        }
        actRpc("connect", { url, p -> api.connect(url, p, endpoint) }) { cdp ->
            _state.update { it.copy(cdp = cdp) }
            notify(if (cdp.connected) AdminNotice(res = Res.string.gwa3_browser_connected) else AdminNotice(res = Res.string.gwa3_browser_not_connected, error = true))
        }
    }

    fun disconnect() = actRpc("disconnect", { url, p -> api.disconnect(url, p) }) { cdp ->
        _state.update { it.copy(cdp = cdp) }
        notify(AdminNotice(res = Res.string.gwa3_browser_disconnected))
    }
}

@Composable
internal fun BrowserCdpPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: BrowserCdpViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    AdminScaffold(stringResource(Res.string.gwa3_browser), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val cdp = state.cdp
        val error = state.loadError
        if (cdp == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        AdminHint(stringResource(Res.string.gwa3_browser_intro))
        Section(stringResource(Res.string.gwa3_browser)) {
            AdminValueRow(
                stringResource(Res.string.gwa3_browser_state),
                if (cdp.connected) stringResource(Res.string.gwa3_browser_attached, cdp.url ?: "?") else stringResource(Res.string.gwa3_browser_own),
                valueColor = if (cdp.connected) Theme[colors][success] else null,
            )
            if (cdp.messages.isNotEmpty()) {
                Divider()
                AdminOutput(cdp.messages)
            }
            AdminButtons {
                val connect = stringResource(Res.string.gwa3_browser_connect)
                val form = AdminForm(
                    title = connect,
                    message = stringResource(Res.string.gwa3_browser_connect_detail),
                    fields = listOf(AdminField("url", stringResource(Res.string.gwa3_browser_endpoint), placeholder = "http://127.0.0.1:9222", initial = cdp.url.orEmpty())),
                    confirm = connect,
                ) { v -> model.connect(v["url"].orEmpty()) }
                Button(connect, onClick = { forms.open(form) }, size = ButtonSize.Small, leadingIcon = Lucide.Plug, enabled = busy == null, loading = busy == "connect")
                if (cdp.connected) {
                    val disconnect = stringResource(Res.string.gwa3_browser_disconnect)
                    val ask = AdminAsk(disconnect, stringResource(Res.string.gwa3_browser_disconnect_detail), disconnect, destructive = true, run = model::disconnect)
                    Button(disconnect, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Unplug, enabled = busy == null, loading = busy == "disconnect")
                }
            }
        }
        AdminHint(stringResource(Res.string.gwa3_browser_how))
    }
    AdminConfirmDialog(confirm)
    AdminFormDialog(forms.form, forms::dismiss)
}

/** The icon the hub shows for the browser page. */
internal val BrowserCdpIcon get() = Lucide.Chrome
