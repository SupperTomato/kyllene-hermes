package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.CircleStop
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Stethoscope
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.AdminActionStart
import dev.hermeskotlin.core.admin.AdminActionStatus
import dev.hermeskotlin.core.admin.CliExecApi
import dev.hermeskotlin.core.admin.CliExecResult
import dev.hermeskotlin.core.admin.GatewayHealth
import dev.hermeskotlin.core.admin.MaintenanceApi
import dev.hermeskotlin.core.admin.SystemStats
import dev.hermeskotlin.core.admin.UpdateCheck
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** A background action this page started and follows: what it is, and its last status read. */
data class FollowedAction(val name: String, val actionId: String? = null, val status: AdminActionStatus? = null, val lostTrack: Boolean = false) {
    val running: Boolean get() = !lostTrack && (status?.running ?: true)
}

data class MaintenanceUiState(
    val health: GatewayHealth? = null,
    val stats: SystemStats? = null,
    val update: UpdateCheck? = null,
    val loadError: AdminNotice? = null,
    val loading: Boolean = false,
    val action: FollowedAction? = null,
    /** Where the last backup was written on the gateway. */
    val backupArchive: String? = null,
    /** A doctor fix run as `hermes …` from its result, and what it printed. */
    val remedyRun: Pair<String, CliExecResult>? = null,
)

class MaintenanceViewModel(
    private val api: MaintenanceApi,
    diagnostics: DiagnosticsLog?,
    /** Runs a doctor finding's `hermes …` fix; without it the fix is only shown. */
    private val cli: CliExecApi? = null,
) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(MaintenanceUiState())
    val state: StateFlow<MaintenanceUiState> = _state.asStateFlow()
    private var follow: Job? = null

    override fun reset() {
        follow?.cancel()
        _state.value = MaintenanceUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, _ -> api.health(url) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { health ->
            _state.update { it.copy(health = health, loading = false) }
            readStats()
            checkUpdate(force = false)
        }
    }

    private fun readStats() {
        val url = gateway ?: return
        viewModelScope.launch {
            (api.systemStats(url) as? ApiResult.Success)?.value?.let { stats -> if (gateway == url) _state.update { it.copy(stats = stats) } }
        }
    }

    /** Asks whether a newer Hermes is out; [force] skips the gateway's day-long cache. */
    fun checkUpdate(force: Boolean) {
        if (force) {
            act("check", { url, p -> api.checkUpdate(url, p, true) }) { check -> _state.update { it.copy(update = check) } }
        } else {
            val url = gateway ?: return
            val p = profile
            viewModelScope.launch {
                (api.checkUpdate(url, p, false) as? ApiResult.Success)?.value?.let { check -> if (gateway == url) _state.update { it.copy(update = check) } }
            }
        }
    }

    fun startUpdate() = start("update") { url, _ -> api.startUpdate(url) }

    fun cancelUpdate() {
        val id = _state.value.action?.takeIf { it.name == MaintenanceApi.ACTION_UPDATE }?.actionId
        act("cancel-update", { url, _ -> api.cancelUpdate(url, id) }) { notify(AdminNotice(res = Res.string.gwadmin_update_cancel_sent)) }
    }

    fun setChannel(channel: String) =
        act("channel", { url, p -> api.setUpdateChannel(url, p, channel) }) {
            notify(AdminNotice(res = Res.string.gwadmin_update_channel_set, args = listOf(channel)))
            checkUpdate(force = true)
        }

    fun restart() = start("restart") { url, p -> api.restart(url, p) }

    fun drain(cancel: Boolean) =
        act("drain", { url, _ -> api.drain(url, cancel) }) {
            notify(AdminNotice(res = if (cancel) Res.string.gwadmin_drain_cancelled else Res.string.gwadmin_drain_started))
        }

    fun doctor() = start("doctor") { url, p -> api.doctor(url, p) }

    fun audit() = start("audit") { url, p -> api.securityAudit(url, p) }

    fun backup() = start("backup") { url, p -> api.backup(url, p) }

    fun promptSize() = start("prompt-size") { url, p -> api.promptSize(url, p) }

    fun dump() = start("dump") { url, p -> api.dump(url, p) }

    fun configMigrate() = start("config-migrate") { url, p -> api.configMigrate(url, p) }

    /** Whether a doctor finding's `hermes …` fix can be run from here. */
    val canRunHermes: Boolean get() = cli != null

    /** Runs `hermes [argv]` on the gateway (the page asked first) and keeps its output under the doctor's results. */
    fun runHermes(argv: List<String>) {
        val run = cli ?: return
        val line = (listOf("hermes") + argv).joinToString(" ")
        actRpc("remedy", { url, p -> run.run(url, p, argv) }) { result ->
            _state.update { it.copy(remedyRun = line to result) }
            notify(
                when {
                    result.blocked -> AdminNotice(raw = result.hint, error = true)
                    result.code == 0 -> AdminNotice(res = Res.string.gwadmin_action_done)
                    else -> AdminNotice(res = Res.string.gwadmin_action_failed, args = listOf(result.code.toString()), error = true)
                },
            )
        }
    }

    /** Starts a background action and follows its log until it ends. */
    private fun start(key: String, call: suspend (GatewayUrl, String?) -> ApiResult<AdminActionStart>) {
        if (_state.value.action?.running == true) return
        act(key, call) { started ->
            when {
                !started.ok -> notify(AdminNotice(raw = started.message ?: started.error, error = true))
                started.name.isBlank() -> notify(AdminNotice(res = Res.string.gwadmin_action_unnamed, error = true))
                else -> {
                    _state.update { it.copy(action = FollowedAction(started.name, started.actionId), backupArchive = started.archive ?: it.backupArchive) }
                    followAction()
                }
            }
        }
    }

    private fun followAction() {
        val url = gateway ?: return
        val p = profile
        follow?.cancel()
        follow = viewModelScope.launch {
            var misses = 0
            while (true) {
                val action = _state.value.action ?: return@launch
                when (val read = api.actionStatus(url, action.name, p, lines = if (action.name == MaintenanceApi.ACTION_DOCTOR) 2000 else 200, actionId = action.actionId)) {
                    is ApiResult.Success -> {
                        misses = 0
                        _state.update { it.copy(action = action.copy(status = read.value)) }
                        if (!read.value.running) {
                            notify(
                                if (read.value.exitCode == 0) AdminNotice(res = Res.string.gwadmin_action_done)
                                else AdminNotice(res = Res.string.gwadmin_action_failed, args = listOf(read.value.exitCode?.toString() ?: "?"), error = true),
                            )
                            if (action.name == MaintenanceApi.ACTION_UPDATE) checkUpdate(force = false)
                            return@launch
                        }
                    }
                    // A restart or an update takes the gateway down for a while: keep asking.
                    is ApiResult.Unavailable -> if (++misses > MAX_MISSES) {
                        _state.update { it.copy(action = action.copy(lostTrack = true)) }
                        notify(AdminNotice(res = Res.string.gwadmin_action_lost, error = true))
                        return@launch
                    }
                    else -> {
                        _state.update { it.copy(action = action.copy(lostTrack = true)) }
                        failure(read)?.let(::notify)
                        return@launch
                    }
                }
                delay(POLL_MS)
            }
        }
    }

    companion object {
        private const val POLL_MS = 1_500L

        /** Reads in a row that may fail while the gateway restarts: about three minutes. */
        private const val MAX_MISSES = 120
    }
}

@Composable
internal fun MaintenancePage(
    gateway: GatewayUrl,
    profile: String?,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    /** Opens another admin page: a doctor finding's fix may be on it. */
    onOpen: (AdminSection) -> Unit = {},
    model: MaintenanceViewModel = koinViewModel(),
) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    AdminScaffold(stringResource(Res.string.gwadmin_maintenance), onBack, loading = state.loading, onRefresh = model::refresh) {
        val error = state.loadError
        if (state.health == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        StatusSection(state)
        // The host every few seconds while this page is in sight, with a pause (GatewayEvents3HostStats.kt).
        GevLiveHostStats(gateway, profile)
        HostExtrasSection(gateway)
        UpdateSection(state, busy, confirm, model)
        val running = state.action?.running == true
        Section(stringResource(Res.string.gwadmin_section_gateway)) {
            AdminButtons {
                val restart = stringResource(Res.string.gwadmin_restart)
                val restartAsk = AdminAsk(restart, stringResource(Res.string.gwadmin_restart_detail), restart, destructive = true, run = model::restart)
                Button(restart, onClick = { confirm.ask(restartAsk) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RotateCcw, enabled = !running && busy == null, loading = busy == "restart")
                val drain = stringResource(Res.string.gwadmin_drain)
                val drainAsk = AdminAsk(drain, stringResource(Res.string.gwadmin_drain_detail), drain) { model.drain(cancel = false) }
                Button(drain, onClick = { confirm.ask(drainAsk) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Pause, enabled = busy == null)
                val undrain = stringResource(Res.string.gwadmin_drain_cancel)
                val undrainAsk = AdminAsk(undrain, stringResource(Res.string.gwadmin_drain_cancel_detail), undrain) { model.drain(cancel = true) }
                Button(undrain, onClick = { confirm.ask(undrainAsk) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.Play, enabled = busy == null)
            }
            Divider()
            AdminButtons {
                Button(stringResource(Res.string.gwadmin_doctor), onClick = model::doctor, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Stethoscope, enabled = !running && busy == null, loading = busy == "doctor")
                Button(stringResource(Res.string.gwadmin_audit), onClick = model::audit, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.ShieldCheck, enabled = !running && busy == null, loading = busy == "audit")
                val backup = stringResource(Res.string.gwadmin_backup)
                val backupAsk = AdminAsk(backup, stringResource(Res.string.gwadmin_backup_detail), backup, run = model::backup)
                Button(backup, onClick = { confirm.ask(backupAsk) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Archive, enabled = !running && busy == null, loading = busy == "backup")
            }
            Divider()
            MoreOperationsButtons(running, busy, confirm, model)
            state.backupArchive?.let {
                Divider()
                AdminValueRow(stringResource(Res.string.gwadmin_backup_where), it, mono = true)
            }
        }
        state.action?.let { action ->
            if (action.name == MaintenanceApi.ACTION_DOCTOR && action.status?.running == false) {
                DoctorResultsSection(action, state.remedyRun, busy, confirm, model.canRunHermes, onRunHermes = model::runHermes, onOpen = onOpen)
            } else {
                FollowedActionSection(action)
            }
        }
    }
    AdminConfirmDialog(confirm)
}

@Composable
private fun StatusSection(state: MaintenanceUiState) {
    Section(stringResource(Res.string.gwadmin_section_status)) {
        val health = state.health ?: return@Section
        AdminValueRow(
            stringResource(Res.string.gwadmin_hermes_version),
            listOfNotNull(health.displayVersion ?: health.version, health.commit?.take(7)).joinToString(" · ").ifBlank { "?" },
            valueColor = if (health.ok) Theme[colors][success] else Theme[colors][danger],
        )
        val stats = state.stats ?: return@Section
        Divider()
        AdminValueRow(stringResource(Res.string.gwadmin_host), listOfNotNull(stats.system, stats.release, stats.arch).joinToString(" · ").ifBlank { "?" })
        stats.cpuPercent?.let {
            Divider()
            AdminValueRow(stringResource(Res.string.gwadmin_cpu), "${it.toInt()}% · ${stats.cpuCount ?: "?"} · ${stats.loadAvg.joinToString(" ") { v -> ((v * 100).toLong() / 100.0).toString() }}")
        }
        stats.memory?.let {
            Divider()
            AdminValueRow(stringResource(Res.string.gwadmin_memory), "${bytesText(it.used)} / ${bytesText(it.total)}")
        }
        stats.disk?.let {
            Divider()
            AdminValueRow(stringResource(Res.string.gwadmin_disk), "${bytesText(it.used)} / ${bytesText(it.total)}", valueColor = if ((it.percent ?: 0.0) > 90) Theme[colors][warning] else null)
        }
        stats.uptimeSeconds?.let {
            Divider()
            AdminValueRow(stringResource(Res.string.gwadmin_uptime), stringResource(Res.string.gwadmin_uptime_value, (it / 86_400).toInt(), (it / 3_600 % 24).toInt()))
        }
    }
}

@Composable
private fun UpdateSection(state: MaintenanceUiState, busy: String?, confirm: AdminConfirmState, model: MaintenanceViewModel) {
    Section(stringResource(Res.string.gwadmin_section_update)) {
        val check = state.update
        when {
            check == null -> AdminValueRow(stringResource(Res.string.gwadmin_update), stringResource(Res.string.gwadmin_update_checking))
            check.updateAvailable -> AdminValueRow(
                stringResource(Res.string.gwadmin_update_available),
                listOfNotNull(check.message, check.behind?.takeIf { it > 0 }?.let { stringResource(Res.string.gwadmin_update_behind, it) }).joinToString(" · "),
                valueColor = Theme[colors][warning],
            )
            else -> AdminValueRow(stringResource(Res.string.gwadmin_update), check.message ?: stringResource(Res.string.gwadmin_update_current))
        }
        if (check != null && check.commits.isNotEmpty()) {
            Divider()
            AdminOutput(check.commits.take(8).map { "${it.sha}  ${it.summary}" })
        }
        if (check != null && !check.canApply && !check.updateCommand.isNullOrBlank()) {
            Divider()
            AdminValueRow(stringResource(Res.string.gwadmin_update_command), check.updateCommand.orEmpty(), mono = true)
        }
        Divider()
        AdminButtons {
            Button(stringResource(Res.string.gwadmin_update_check), onClick = { model.checkUpdate(force = true) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw, enabled = busy == null, loading = busy == "check")
            val running = state.action?.let { it.running && it.name == MaintenanceApi.ACTION_UPDATE } == true
            if (check?.updateAvailable == true && check.canApply && !running) {
                val update = stringResource(Res.string.gwadmin_update_now)
                val ask = AdminAsk(update, stringResource(Res.string.gwadmin_update_now_detail), update, run = model::startUpdate)
                Button(update, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, leadingIcon = Lucide.Download, enabled = busy == null && state.action?.running != true, loading = busy == "update")
            }
            if (running) {
                val stop = stringResource(Res.string.gwadmin_update_cancel)
                val ask = AdminAsk(stop, stringResource(Res.string.gwadmin_update_cancel_detail), stop, destructive = true, run = model::cancelUpdate)
                Button(stop, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Danger, leadingIcon = Lucide.CircleStop, enabled = busy == null)
            }
        }
        if (check?.channelSelectable == true) {
            Divider()
            AdminButtons {
                for (channel in MaintenanceApi.UPDATE_CHANNELS) {
                    val label = stringResource(Res.string.gwadmin_update_channel, channel)
                    val ask = AdminAsk(label, stringResource(Res.string.gwadmin_update_channel_detail, channel), label) { model.setChannel(channel) }
                    Button(
                        channel,
                        onClick = { confirm.ask(ask) },
                        size = ButtonSize.Small,
                        variant = if (check.channel == channel) ButtonVariant.Primary else ButtonVariant.Ghost,
                        enabled = busy == null && check.channel != channel,
                    )
                }
            }
        }
    }
}

/** A followed background action: running, done or failed, and the tail of its log. */
@Composable
internal fun FollowedActionSection(action: FollowedAction) {
    Section(stringResource(Res.string.gwadmin_section_output, action.name)) {
        val status = action.status
        AdminValueRow(
            stringResource(Res.string.gwadmin_action_state),
            when {
                action.lostTrack -> stringResource(Res.string.gwadmin_action_lost)
                status == null || status.running -> stringResource(Res.string.gwadmin_action_running)
                status.exitCode == 0 -> stringResource(Res.string.gwadmin_action_done)
                else -> stringResource(Res.string.gwadmin_action_failed, status.exitCode?.toString() ?: "?")
            },
            valueColor = when {
                status?.succeeded == true -> Theme[colors][success]
                status != null && !status.running -> Theme[colors][danger]
                else -> null
            },
        )
        status?.lines?.takeIf { it.isNotEmpty() }?.let {
            Divider()
            AdminOutput(it.takeLast(120))
        }
    }
}
