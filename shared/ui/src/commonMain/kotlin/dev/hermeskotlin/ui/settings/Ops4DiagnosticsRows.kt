package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Share2
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.crash.CrashReports
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.diagnostics.Ops4DiagnosticsBundle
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
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › About › Diagnostics (round 4, ops4): Share diagnostics builds a ZIP on this device and hands it to the
 * system's share sheet (the desktop opens it), only on the tap. Nothing here is sent anywhere by itself.
 */
@Composable
internal fun Ops4DiagnosticsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val media = rememberMediaActions()
    val deviceLines = rememberOps4DeviceLines()
    val version = LocalAppVersion.current ?: "?"
    val scope = rememberCoroutineScope()
    var building by remember { mutableStateOf(false) }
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
                    timing = null,
                    crash = runCatching { koin?.getOrNull<CrashReports>()?.pending?.value }.getOrNull(),
                )
                val bytes = withContext(Dispatchers.Default) { Ops4DiagnosticsBundle.zip(input) }
                media.share(bytes, Ops4DiagnosticsBundle.fileName(now))
            } finally {
                building = false
            }
        }
    }
}

/** This device's system, model and notification state for the bundle, read when it's built; no names or addresses. */
@Composable
internal expect fun rememberOps4DeviceLines(): () -> List<String>
