package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chat: the notice when a bot starts using its browser or screen (on), its phone notification through the
 * notification settings' gate (off), and the bots it was turned off for, to bring them back.
 */
@Composable
internal fun ScreenUseSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val s = settings.roomsBots
    SwitchRow(
        title = stringResource(Res.string.screenuse_setting),
        detail = stringResource(Res.string.screenuse_setting_detail),
        checked = s.screenUseNotice,
        onCheckedChange = { on -> onUpdate { it.copy(roomsBots = it.roomsBots.copy(screenUseNotice = on)) } },
        icon = Lucide.Globe,
    )
    // A notification only means something where the app posts them through the gate: the phone.
    if (!isDesktop) SwitchRow(
        title = stringResource(Res.string.screenuse_notify_setting),
        detail = stringResource(Res.string.screenuse_notify_setting_detail),
        checked = s.notifyScreenUse,
        enabled = s.screenUseNotice,
        onCheckedChange = { on -> onUpdate { it.copy(roomsBots = it.roomsBots.copy(notifyScreenUse = on)) } },
    )
    if (s.screenUseQuietBots.isNotEmpty()) {
        val launch = stringResource(Res.string.screenuse_default_bot)
        SwitchRow(
            title = stringResource(Res.string.screenuse_muted_bots, s.screenUseQuietBots.joinToString(", ") { it.ifEmpty { launch } }),
            detail = stringResource(Res.string.screenuse_muted_bots_detail),
            checked = true,
            onCheckedChange = { onUpdate { it.copy(roomsBots = it.roomsBots.copy(screenUseQuietBots = emptySet())) } },
        )
    }
}
