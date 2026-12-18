package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.Flag
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.Trash2
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.crash.CrashReports
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.diagnostics.Ops4DiagnosticsBundle
import dev.hermeskotlin.core.diagnostics.Ops4TimingLog
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppVersion
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › About › Diagnostics (round 4, ops4): Share diagnostics builds a ZIP on this device and hands it to the
 * system's share sheet (the desktop opens it), only on the tap; the connection timing log, off until turned on, and
 * its "Mark a slow moment". Nothing here is sent anywhere by itself.
 */
@Composable
internal fun Ops4DiagnosticsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val timing = remember { koin?.getOrNull<Ops4TimingLog>() }
    val media = rememberMediaActions()
    val deviceLines = rememberOps4DeviceLines()
    val version = LocalAppVersion.current ?: "?"
    val scope = rememberCoroutineScope()
    var building by remember { mutableStateOf(false) }
    var marked by remember { mutableStateOf(false) }
    ActionRow(
        stringResource(if (building) Res.string.ops4_diag_building else Res.string.ops4_diag_share),
        Lucide.Share2,
    ) {
        if (building) return@ActionRow
        building = true
        scope.launch {
            try {
                val now = Clock.System.now().toEpochMilliseconds()
                val input = Ops4DiagnosticsBundle.Input(
                    appVersion = version,
                    platform = if (isDesktop) "desktop" else "android",
                    builtAtMillis = now,
                    deviceLines = runCatching { deviceLines() }.getOrDefault(emptyList()),
                    connection = koin?.getOrNull<GatewayConnection>()?.state?.value?.let(Ops4DiagnosticsBundle::connectionWords) ?: "unknown",
                    gatewayCount = runCatching { koin?.getOrNull<GatewayRepository>()?.all()?.gateways?.size }.getOrNull() ?: 0,
                    settings = settings,
                    events = koin?.getOrNull<DiagnosticsLog>()?.exportText("Luna $version") ?: "",
                    timing = timing?.takeIf { it.entries.value.isNotEmpty() }?.exportText(),
                    crash = runCatching { koin?.getOrNull<CrashReports>()?.pending?.value }.getOrNull(),
                )
                val bytes = withContext(Dispatchers.Default) { Ops4DiagnosticsBundle.zip(input) }
                media.share(bytes, Ops4DiagnosticsBundle.fileName(now))
            } finally {
                building = false
            }
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.ops4_timing),
        detail = stringResource(Res.string.ops4_timing_detail),
        checked = settings.ops4Device.timingLog,
        onCheckedChange = { on -> onUpdate { it.copy(ops4Device = it.ops4Device.copy(timingLog = on)) } },
        icon = Lucide.Timer,
    )
    timing ?: return
    val entries by timing.entries.collectAsState()
    if (settings.ops4Device.timingLog) {
        Divider()
        val connected = koin?.getOrNull<GatewayConnection>()?.state?.collectAsState()?.value is ConnectionState.Connected
        ActionRow(stringResource(if (marked) Res.string.ops4_timing_marked else Res.string.ops4_timing_mark), Lucide.Flag) {
            timing.markSlowMoment(connected)
            marked = true
        }
    }
    if (entries.isNotEmpty()) {
        Divider()
        InfoRow(stringResource(Res.string.ops4_timing_kept), pluralStringResource(Res.plurals.ops4_timing_lines, entries.size, entries.size))
        Divider()
        ActionRow(stringResource(Res.string.ops4_timing_clear), Lucide.Trash2) { timing.clear() }
    }
}

/** This device's system, model and notification state for the bundle, read when it's built; no names or addresses. */
@Composable
internal expect fun rememberOps4DeviceLines(): () -> List<String>
