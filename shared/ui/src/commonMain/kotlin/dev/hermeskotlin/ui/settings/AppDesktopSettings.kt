package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bug
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Megaphone
import com.composables.icons.lucide.MousePointerClick
import com.composables.icons.lucide.RefreshCcw
import com.composables.icons.lucide.Wifi
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.crash.crashCollectorEndpoint
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.sync.SettingsSync
import dev.hermeskotlin.core.sync.SettingsSyncPhase
import dev.hermeskotlin.core.sync.SettingsSyncStatus
import dev.hermeskotlin.core.sync.syncSettingLabel
import dev.hermeskotlin.core.update.UpdateChannel
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.resetTo
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Whether this desktop is Linux, where the PRIMARY selection is. False on a phone. */
internal expect val appDesktopOnLinux: Boolean

/** Whether this is a desktop with a dock or taskbar icon the badge can go on. */
private val dockBadgeAvailable: Boolean get() = isDesktop

/**
 * The Desktop section's rows this area adds: the count on the app's icon, and (Linux) middle-click paste with the
 * PRIMARY selection.
 */
@Composable
internal fun AppDesktopDesktopRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!isDesktop) return
    if (dockBadgeAvailable) {
        SwitchRow(
            title = stringResource(Res.string.appdesk_dock_badge),
            detail = stringResource(Res.string.appdesk_dock_badge_detail),
            checked = settings.dockBadge,
            onCheckedChange = { on -> onUpdate { it.copy(dockBadge = on) } },
            icon = Lucide.Megaphone,
        )
        Divider()
    }
    if (appDesktopOnLinux) {
        SwitchRow(
            title = stringResource(Res.string.appdesk_primary),
            detail = stringResource(Res.string.appdesk_primary_detail),
            checked = settings.primarySelection,
            onCheckedChange = { on -> onUpdate { it.copy(primarySelection = on) } },
            icon = Lucide.MousePointerClick,
        )
        Divider()
    }
}

/**
 * The About section's rows this area adds under Check for updates: the release channel, Wi-Fi only (phone), what's
 * new after an update, and where a crash report may be sent.
 */
@Composable
internal fun AppDesktopUpdateRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (settings.checkForUpdates) {
        Divider()
        Field(stringResource(Res.string.appdesk_update_channel), detail = stringResource(Res.string.appdesk_update_channel_detail)) {
            val labels = mapOf(
                UpdateChannel.Stable to stringResource(Res.string.appdesk_channel_stable),
                UpdateChannel.PreRelease to stringResource(Res.string.appdesk_channel_pre),
            )
            SegmentedControl(
                options = UpdateChannel.entries,
                selected = settings.updateChannel,
                onSelect = { channel -> onUpdate { it.copy(updateChannel = channel) } },
                optionLabel = { labels.getValue(it) },
            )
        }
        if (!isDesktop) {
            Divider()
            SwitchRow(
                title = stringResource(Res.string.appdesk_update_wifi),
                detail = stringResource(Res.string.appdesk_update_wifi_detail),
                checked = settings.updateWifiOnly,
                onCheckedChange = { on -> onUpdate { it.copy(updateWifiOnly = on) } },
                icon = Lucide.Wifi,
            )
        }
        Divider()
        SwitchRow(
            title = stringResource(Res.string.appdesk_whats_new),
            detail = stringResource(Res.string.appdesk_whats_new_detail),
            checked = settings.whatsNew,
            onCheckedChange = { on -> onUpdate { it.copy(whatsNew = on) } },
            icon = Lucide.Download,
        )
    }
    var collectorOpen by remember { mutableStateOf(false) }
    Divider()
    NavRow(
        title = stringResource(Res.string.appdesk_collector),
        detail = crashCollectorEndpoint(settings.crashCollector)?.substringAfter("://") ?: stringResource(Res.string.appdesk_collector_none),
        icon = Lucide.Bug,
        onClick = { collectorOpen = true },
    )
    CrashCollectorDialog(
        visible = collectorOpen,
        current = settings.crashCollector,
        onDismiss = { collectorOpen = false },
        onSave = { address -> collectorOpen = false; onUpdate { it.copy(crashCollector = address) } },
    )
}

/** The collector's address typed in: blank for none; only an `http(s)://` address is taken. */
@Composable
private fun CrashCollectorDialog(visible: Boolean, current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val field = rememberTextFieldState(current)
    val inputMode = LocalInputModeManager.current
    var invalid by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            field.resetTo(current, inputMode)
            invalid = false
        }
    }
    val submit = {
        val typed = field.text.toString().trim()
        if (typed.isNotEmpty() && crashCollectorEndpoint(typed) == null) invalid = true else onSave(typed)
    }
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.appdesk_collector),
        message = stringResource(Res.string.appdesk_collector_detail),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.app_save), onClick = submit, size = ButtonSize.Small)
        },
    ) {
        TextField(
            state = field,
            placeholder = "http://collector.lan:4318",
            error = if (invalid) stringResource(Res.string.appdesk_collector_invalid) else null,
            autofocus = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            onKeyboardAction = { submit() },
        )
    }
}

/**
 * The Backup section's row this area adds: settings sync through the gateway, with where it stands. Turning it on
 * first lists the settings it would share; it's only on once the user says so there. Hidden where the app's graph
 * has no [SettingsSync] (tests, previews).
 */
@Composable
internal fun SettingsSyncRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val sync = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsSync>() }.getOrNull() } ?: return
    val status by sync.status.collectAsState()
    var previewing by remember { mutableStateOf(false) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.appdesk_sync_title),
        detail = if (settings.settingsSync) settingsSyncStatusText(status) else stringResource(Res.string.appdesk_sync_off),
        checked = settings.settingsSync,
        // On shows what it would share first; off is at once.
        onCheckedChange = { on -> if (on) previewing = true else onUpdate { it.copy(settingsSync = false) } },
        icon = Lucide.RefreshCcw,
    )
    if (previewing) {
        SettingsSyncPreviewDialog(
            names = remember(settings) { sync.preview(settings) },
            onDismiss = { previewing = false },
            onConfirm = {
                previewing = false
                onUpdate { it.copy(settingsSync = true) }
            },
        )
    }
}

@Composable
internal fun settingsSyncStatusText(status: SettingsSyncStatus): String = when (status.phase) {
    SettingsSyncPhase.Synced -> stringResource(Res.string.appdesk_sync_synced, status.atMillis?.let { DiagnosticsLog.formatTime(it).substringBeforeLast(':') + " UTC" } ?: "")
    SettingsSyncPhase.Pending -> stringResource(Res.string.appdesk_sync_pending)
    SettingsSyncPhase.Syncing -> stringResource(Res.string.appdesk_sync_syncing)
    SettingsSyncPhase.Offline -> stringResource(Res.string.appdesk_sync_offline)
    SettingsSyncPhase.Refused -> stringResource(Res.string.appdesk_sync_refused)
    SettingsSyncPhase.Unsupported -> stringResource(Res.string.appdesk_sync_unsupported)
    SettingsSyncPhase.Off -> stringResource(Res.string.appdesk_sync_syncing)
}

/** What turning sync on would share, by name, before anything is uploaded. */
@Composable
internal fun SettingsSyncPreviewDialog(names: List<String>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.appdesk_sync_preview_title),
        message = stringResource(Res.string.appdesk_sync_preview_message, names.size),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.appdesk_sync_turn_on), onClick = onConfirm, size = ButtonSize.Small)
        },
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (name in names) {
                Text("• " + syncSettingLabel(name), style = Theme[typography][caption], color = Theme[colors][textSecondary])
            }
        }
    }
}
