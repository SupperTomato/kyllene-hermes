package dev.hermeskotlin.ui.botscreen

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.botscreen.BotScreenAvailability
import dev.hermeskotlin.core.botscreen.BotScreenCopyApi
import dev.hermeskotlin.core.botscreen.BotScreenOffer
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.InfoRow
import dev.hermeskotlin.ui.settings.LunaGroup
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** What the gateway has for a bot's screen: `display.*` itself, and the `luna-screen` plugin's Copy. */
data class BotScreenGatewayInfo(val screen: BotScreenAvailability, val copyPlugin: Boolean?)

/**
 * Settings › Chats › A bot's browser or screen: what this gateway offers for watching a bot's screen (and what it
 * lacks), and the one switch, Copy and Paste with a bot's screen, off. Watching needs no switch: it starts only on a
 * tap, and taking over on a second one.
 */
@Composable
internal fun BotScreenSettingsSection(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val info = rememberBotScreenGatewayInfo()
    LunaGroup(stringResource(Res.string.botscreen_settings_group)) {
        if (info != null) {
            InfoRow(
                stringResource(Res.string.botscreen_settings_gateway),
                stringResource(
                    when (info.screen) {
                        BotScreenAvailability.Offered -> Res.string.botscreen_settings_offered
                        BotScreenAvailability.Missing -> Res.string.botscreen_settings_missing
                        BotScreenAvailability.Unknown -> Res.string.botscreen_settings_unknown
                    },
                ),
                alert = if (info.screen == BotScreenAvailability.Missing) stringResource(Res.string.botscreen_unsupported_body) else null,
            )
        }
        SwitchRow(
            title = stringResource(Res.string.botscreen_settings_clipboard),
            detail = stringResource(Res.string.botscreen_settings_clipboard_detail),
            checked = settings.botScreen.clipboard,
            onCheckedChange = { on -> onUpdate { it.copy(botScreen = it.botScreen.copy(clipboard = on)) } },
            icon = Lucide.ClipboardPaste,
        )
        if (info?.copyPlugin == false && settings.botScreen.clipboard) {
            InfoRow(stringResource(Res.string.botscreen_copy), stringResource(Res.string.botscreen_copy_needs_plugin))
        }
        // How watching and taking over work, in full: the row's two lines would cut it short.
        Text(
            stringResource(Res.string.botscreen_settings_how_detail),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            modifier = Modifier.padding(14.dp),
        )
    }
}

/** Asks the gateway what it has; null without Koin (previews, the settings' own tests) or a connection. */
@Composable
private fun rememberBotScreenGatewayInfo(): BotScreenGatewayInfo? {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val offer = remember(koin) { runCatching { koin?.getOrNull<BotScreenOffer>() }.getOrNull() }
    val copy = remember(koin) { runCatching { koin?.getOrNull<BotScreenCopyApi>() }.getOrNull() }
    val connection = remember(koin) { runCatching { koin?.getOrNull<GatewayConnection>() }.getOrNull() }
    if (offer == null || copy == null || connection == null) return null
    val state by connection.state.collectAsState()
    val connected = state as? ConnectionState.Connected
    val info by produceState<BotScreenGatewayInfo?>(null, connected?.client) {
        if (connected == null) {
            value = null
            return@produceState
        }
        val screen = offer.check()
        val plugin = when (val health = copy.health(connected.gateway)) {
            is ApiResult.Success -> health.value.copy.isNotEmpty() && health.value.copy != "unavailable"
            is ApiResult.Failed -> if (health.status == 404) false else null
            else -> null
        }
        value = BotScreenGatewayInfo(screen, plugin)
    }
    return info
}
