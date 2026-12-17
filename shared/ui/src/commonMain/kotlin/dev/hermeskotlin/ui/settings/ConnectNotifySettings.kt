package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.composables.icons.lucide.BatteryMedium
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareReply
import com.composables.icons.lucide.Server
import dev.hermeskotlin.core.push.NtfyClient
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.normalizedPushServer
import dev.hermeskotlin.core.settings.pushServerOrDefault
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.resetTo
import org.jetbrains.compose.resources.stringResource

/**
 * The Notifications anywhere rows this area adds below its switch: keep running in Battery Saver (phone), the ntfy
 * server, a UnifiedPush distributor (phone), and suggested replies in reply notifications (phone).
 */
@Composable
internal fun ConnectNotifyPushRows(
    settings: AppSettings,
    pushAvailable: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
) {
    if (!pushAvailable) return
    var serverOpen by remember { mutableStateOf(false) }
    if (!isDesktop && settings.pushAnywhere) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.settings_push_battery_saver),
            detail = stringResource(Res.string.settings_push_battery_saver_detail),
            checked = settings.pushInBatterySaver,
            onCheckedChange = { on -> onUpdate { it.copy(pushInBatterySaver = on) } },
            icon = Lucide.BatteryMedium,
        )
    }
    Divider()
    NavRow(
        title = stringResource(Res.string.settings_push_server),
        detail = settings.pushServerOrDefault().substringAfter("://"),
        icon = Lucide.Server,
        onClick = { serverOpen = true },
    )
    PushDistributorRow(settings, onUpdate)
    if (!isDesktop) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.settings_notify_suggested_replies),
            detail = stringResource(Res.string.settings_notify_suggested_replies_detail),
            checked = settings.notifySuggestedReplies,
            onCheckedChange = { on -> onUpdate { it.copy(notifySuggestedReplies = on) } },
            icon = Lucide.MessageSquareReply,
        )
    }
    PushServerDialog(
        visible = serverOpen,
        current = settings.pushServer,
        onDismiss = { serverOpen = false },
        onSave = { server -> serverOpen = false; onUpdate { it.copy(pushServer = server) } },
    )
}

/** The Chat section's rows this area adds: the offline outbox and background work. */
@Composable
internal fun ConnectNotifyChatRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.settings_offline_outbox),
        detail = stringResource(Res.string.settings_offline_outbox_detail),
        checked = settings.offlineOutbox,
        onCheckedChange = { on -> onUpdate { it.copy(offlineOutbox = on) } },
        icon = Lucide.Inbox,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.settings_background_work),
        detail = stringResource(Res.string.settings_background_work_detail),
        checked = settings.backgroundWorkIndicators,
        onCheckedChange = { on -> onUpdate { it.copy(backgroundWorkIndicators = on) } },
        icon = Lucide.SquareTerminal,
    )
}

/**
 * The ntfy server typed in: blank goes back to ntfy.sh. Only an `https://` origin is taken, as the gateway's plugin
 * takes only that; a change gives this device a new push identity there (see `PushSetup`).
 */
@Composable
private fun PushServerDialog(visible: Boolean, current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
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
        val server = normalizedPushServer(typed)
        if (typed.isNotEmpty() && server == null) invalid = true else onSave(server.orEmpty())
    }
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.settings_push_server),
        message = stringResource(Res.string.settings_push_server_detail),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.app_save), onClick = submit, size = ButtonSize.Small)
        },
    ) {
        TextField(
            state = field,
            placeholder = NtfyClient.DEFAULT_SERVER,
            error = if (invalid) stringResource(Res.string.settings_push_server_invalid) else null,
            autofocus = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            onKeyboardAction = { submit() },
        )
    }
}
