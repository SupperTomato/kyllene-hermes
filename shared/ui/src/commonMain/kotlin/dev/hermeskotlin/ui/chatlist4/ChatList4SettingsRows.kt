package dev.hermeskotlin.ui.chatlist4

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Route
import com.composables.icons.lucide.Server
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chats › Chat list › Across gateways (chatlist4): the other signed-in gateways' chats in the list. Each
 * row starts with its divider but the first.
 */
@Composable
internal fun ChatList4SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val chatList4 = settings.chatList4
    SwitchRow(
        title = stringResource(Res.string.port4_chatlist4_other_chats),
        detail = stringResource(Res.string.port4_chatlist4_other_chats_detail),
        checked = chatList4.otherGatewaysChats,
        onCheckedChange = { on -> onUpdate { it.copy(chatList4 = it.chatList4.copy(otherGatewaysChats = on)) } },
        icon = Lucide.Server,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_chatlist4_other_bots),
        detail = stringResource(Res.string.port4_chatlist4_other_bots_detail),
        checked = chatList4.otherGatewaysBots,
        onCheckedChange = { on -> onUpdate { it.copy(chatList4 = it.chatList4.copy(otherGatewaysBots = on)) } },
        icon = Lucide.Bot,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_chatlist4_relay),
        detail = stringResource(Res.string.port4_chatlist4_relay_detail),
        checked = settings.chatList4Relay,
        onCheckedChange = { on -> onUpdate { it.copy(chatList4Relay = on) } },
        icon = Lucide.Route,
    )
    if (settings.chatList4Relay) RelayStatusLines()
}
