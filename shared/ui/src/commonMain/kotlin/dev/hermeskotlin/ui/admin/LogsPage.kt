package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import dev.hermeskotlin.core.admin.MaintenanceApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class LogsUiState(
    val file: String = MaintenanceApi.LOG_FILES.first(),
    val level: String = "ALL",
    val search: String = "",
    val lines: List<String>? = null,
    val loadError: AdminNotice? = null,
    val loading: Boolean = false,
    /** Read again every few seconds while the page is open. */
    val follow: Boolean = false,
)

/** The gateway's log files, read on the gateway with its own filters; following them reads again every few seconds. */
class LogsViewModel(private val api: MaintenanceApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(LogsUiState())
    val state: StateFlow<LogsUiState> = _state.asStateFlow()
    private var follower: Job? = null

    override fun reset() {
        follower?.cancel()
        _state.value = LogsUiState()
    }

    override fun refresh() {
        val s = _state.value
        _state.update { it.copy(loading = true, loadError = null) }
        load(
            { url, p -> api.logs(url, p, s.file, LINES, s.level, s.search) },
            onError = { e -> _state.update { it.copy(loading = false, loadError = e) } },
        ) { log -> _state.update { it.copy(lines = log.lines, loading = false) } }
    }

    fun pick(file: String? = null, level: String? = null, search: String? = null) {
        _state.update { it.copy(file = file ?: it.file, level = level ?: it.level, search = search ?: it.search, lines = if (file != null) null else it.lines) }
        refresh()
    }

    fun setFollow(on: Boolean) {
        _state.update { it.copy(follow = on) }
        follower?.cancel()
        if (!on) return
        follower = viewModelScope.launch {
            while (isActive) {
                delay(FOLLOW_MS)
                val url = gateway ?: return@launch
                val s = _state.value
                val read = api.logs(url, profile, s.file, LINES, s.level, s.search)
                if (gateway == url && read is ApiResult.Success && _state.value.file == s.file) _state.update { it.copy(lines = read.value.lines) }
            }
        }
    }

    /** Stops following when the page goes away: nothing reads in the background. */
    fun stopFollowing() = setFollow(false)

    companion object {
        const val LINES = 300
        private const val FOLLOW_MS = 3_000L
    }
}

@OptIn(ExperimentalLayoutApi::class, kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun LogsPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: LogsViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    androidx.compose.runtime.DisposableEffect(model) { onDispose { model.stopFollowing() } }
    val state by model.state.collectAsStateWithLifecycle()
    val search = rememberTextFieldState(state.search)
    LaunchedEffect(search) {
        snapshotFlow { search.text.toString() }.debounce(500).collect { if (it != model.state.value.search) model.pick(search = it) }
    }
    AdminScaffold(stringResource(Res.string.gwadmin_logs), onBack, loading = state.loading, onRefresh = model::refresh) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (file in MaintenanceApi.LOG_FILES) Chip(file, selected = state.file == file, onClick = { model.pick(file = file) })
        }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (level in MaintenanceApi.LOG_LEVELS) Chip(level.lowercase(), selected = state.level == level, onClick = { model.pick(level = level) })
        }
        TextField(state = search, placeholder = stringResource(Res.string.gwadmin_logs_search), leadingIcon = Lucide.Search, clearable = true)
        Section(stringResource(Res.string.gwadmin_logs_lines, state.file)) {
            SwitchRow(stringResource(Res.string.gwadmin_logs_follow), stringResource(Res.string.gwadmin_logs_follow_detail), state.follow, model::setFollow)
            val lines = state.lines
            val error = state.loadError
            when {
                lines == null && error != null -> AdminLoadError(error, model::refresh)
                lines == null -> AdminLoading()
                lines.isEmpty() -> AdminHint(stringResource(Res.string.gwadmin_logs_empty))
                // Newest last, as a log reads; the gateway already cut it to the last lines.
                else -> AdminOutput(lines)
            }
        }
    }
}
