package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.halo
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import org.jetbrains.compose.resources.stringResource

/** Settings › Connected devices: the watches Luna talks to, and how. Saved as it changes. */
@Composable
fun ConnectedDevicesScreen(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, onBack: () -> Unit) {
    PlatformBackHandler(enabled = true, onBack = onBack)
    ConnectedDevicesView(settings, onUpdate, onBack)
}

/** The page itself, stateless, so previews can draw it. */
@Composable
internal fun ConnectedDevicesView(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, onBack: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Theme[colors][background])
            .halo()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            SubpageHeader(stringResource(Res.string.settings_connected_devices), onBack = onBack)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Section(stringResource(Res.string.connected_devices_section_wear)) {
                    Text(
                        stringResource(Res.string.connected_devices_wear_detail),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][textTertiary],
                        modifier = Modifier.padding(14.dp),
                    )
                }
                // Round 3's wearables (wear3): the Bluetooth voice pendant.
                Wear3PendantSection(settings, onUpdate)
                Wear3VisionSection(settings, onUpdate)
            }
        }
    }
}

/** Which line the Settings row shows. Kept apart from the words so a test can check the choice without Compose. */
internal enum class ConnectedDevicesLine { Watch, WatchAndPendant }

/** The Wear OS watch, and the voice pendant while it's on. */
internal fun connectedDevicesLine(settings: AppSettings): ConnectedDevicesLine =
    if (settings.wear3Device.pendant) ConnectedDevicesLine.WatchAndPendant else ConnectedDevicesLine.Watch

/** The Settings row's line. */
@Composable
internal fun connectedDevicesSummary(settings: AppSettings): String = stringResource(
    when (connectedDevicesLine(settings)) {
        ConnectedDevicesLine.Watch -> Res.string.settings_connected_devices_watch
        ConnectedDevicesLine.WatchAndPendant -> Res.string.settings_connected_devices_watch_pendant
    },
)
