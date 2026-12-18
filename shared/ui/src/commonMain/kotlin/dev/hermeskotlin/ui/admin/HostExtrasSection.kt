package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.ClipboardCopy
import com.composables.icons.lucide.FileCog
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Ruler
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.CliExecResult
import dev.hermeskotlin.core.admin.DoctorArea
import dev.hermeskotlin.core.admin.DoctorCheck
import dev.hermeskotlin.core.admin.DoctorOutput
import dev.hermeskotlin.core.admin.DoctorRemedy
import dev.hermeskotlin.core.admin.DoctorStatus
import dev.hermeskotlin.core.admin.GpuCard
import dev.hermeskotlin.core.admin.GpuTelemetry
import dev.hermeskotlin.core.admin.HostAwake
import dev.hermeskotlin.core.admin.HostExtrasApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class HostExtrasUiState(
    /** Null until read, or when the host plugin isn't there. */
    val awake: HostAwake? = null,
    val gpu: GpuTelemetry? = null,
)

/** The `kyllene-host` plugin's extras: keeping the host awake, and its GPUs' temperatures. Nothing shows without it. */
class HostExtrasViewModel(private val api: HostExtrasApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(HostExtrasUiState())
    val state: StateFlow<HostExtrasUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = HostExtrasUiState()
    }

    override fun refresh() {
        val url = gateway ?: return
        viewModelScope.launch {
            // Quietly nothing when the plugin isn't installed: a 404 is no row at all.
            (api.awake(url) as? ApiResult.Success)?.value?.let { awake -> if (gateway == url) _state.update { it.copy(awake = awake) } }
        }
    }

    /** One GPU read; called on a timer only while the page is on screen. */
    suspend fun readGpu(): Int {
        val url = gateway ?: return DEFAULT_GPU_S
        val read = api.gpu(url)
        if (gateway != url) return DEFAULT_GPU_S
        val telemetry = (read as? ApiResult.Success)?.value
        _state.update { it.copy(gpu = telemetry) }
        return (telemetry?.refreshSeconds ?: DEFAULT_GPU_S).coerceIn(5, 300)
    }

    fun setAwake(on: Boolean) = act("awake", { url, _ -> api.setAwake(url, on) }) { awake ->
        _state.update { it.copy(awake = awake) }
        awake.error?.let { notify(AdminNotice(raw = it, error = true)) }
    }

    companion object {
        private const val DEFAULT_GPU_S = 15
    }
}

@Composable
internal fun HostExtrasSection(gateway: GatewayUrl, model: HostExtrasViewModel = koinViewModel()) {
    LaunchedEffect(gateway) { model.bind(gateway, null) }
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Temperatures are read only while this page is on screen and the app in front.
    LaunchedEffect(gateway, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) delay(model.readGpu() * 1_000L)
        }
    }
    val confirm = rememberAdminConfirm()
    val awake = state.awake
    val gpu = state.gpu
    if ((awake == null || !awake.supported) && (gpu == null || (gpu.cards.isEmpty() && gpu.errors.isEmpty()))) return
    Section(stringResource(Res.string.gwa3_host_title)) {
        AdminNoticeLine(notice)
        if (awake != null && awake.supported) {
            val onAsk = AdminAsk(stringResource(Res.string.gwa3_awake_on), stringResource(Res.string.gwa3_awake_on_detail), stringResource(Res.string.gwa3_awake_on)) { model.setAwake(true) }
            val offAsk = AdminAsk(stringResource(Res.string.gwa3_awake_off), stringResource(Res.string.gwa3_awake_off_detail), stringResource(Res.string.gwa3_awake_off)) { model.setAwake(false) }
            SwitchRow(
                stringResource(Res.string.gwa3_awake),
                if (awake.awake) stringResource(Res.string.gwa3_awake_held, awake.mechanism ?: "?") else stringResource(Res.string.gwa3_awake_free),
                checked = awake.awake,
                onCheckedChange = { on -> confirm.ask(if (on) onAsk else offAsk) },
                enabled = busy == null,
            )
        }
        if (gpu != null) {
            gpu.cards.forEach { card ->
                Divider()
                GpuCardRows(card)
            }
            gpu.errors.forEach { AdminHint(it) }
            if (gpu.cards.isNotEmpty()) AdminHint(stringResource(Res.string.gwa3_gpu_scale_note))
        }
    }
    AdminConfirmDialog(confirm)
}

@Composable
private fun GpuCardRows(card: GpuCard) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            listOf(card.name.ifBlank { card.vendor }, if (card.stale) stringResource(Res.string.gwa3_gpu_stale) else null).filterNotNull().joinToString(" · "),
            style = Theme[typography][body],
            color = Theme[colors][text],
        )
        for (sensor in card.sensors) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(gpuSensorLabel(sensor.name), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.width(84.dp))
                val fraction = sensor.fraction ?: 0f
                val barColor = when {
                    sensor.nearSlowdown -> Theme[colors][danger]
                    fraction > 0.75f -> Theme[colors][warning]
                    else -> Theme[colors][success]
                }
                Box(Modifier.weight(1f).height(6.dp).background(Theme[colors][dev.hermeskotlin.designsystem.surface3], RoundedCornerShape(3.dp))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(barColor, RoundedCornerShape(3.dp)))
                }
                Text(
                    sensor.celsius?.let { "${it.toInt()} °C" + (sensor.slowdownCelsius?.let { s -> " / ${s.toInt()}" } ?: "") } ?: "—",
                    style = Theme[typography][code],
                    color = if (sensor.nearSlowdown) Theme[colors][danger] else Theme[colors][textSecondary],
                )
            }
        }
    }
}

@Composable
private fun gpuSensorLabel(name: String): String = when (name) {
    "edge" -> stringResource(Res.string.gwa3_gpu_edge)
    "hotspot" -> stringResource(Res.string.gwa3_gpu_hotspot)
    "memory" -> stringResource(Res.string.gwa3_gpu_memory)
    else -> stringResource(Res.string.gwa3_gpu_core)
}
