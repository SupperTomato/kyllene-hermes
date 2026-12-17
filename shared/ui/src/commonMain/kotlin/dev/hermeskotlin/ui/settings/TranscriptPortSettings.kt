package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.ChatSwipeAction
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.isDesktop
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.KeyboardOff
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.PanelRight
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The chat transcript and composer's own settings, under Show tool activity: each row starts with its divider, so the
 * section reads as one list.
 */
@Composable
internal fun TranscriptPortSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.settings_show_routines),
        detail = stringResource(Res.string.settings_show_routines_detail),
        checked = settings.showRoutines,
        onCheckedChange = { on -> onUpdate { it.copy(showRoutines = on) } },
        icon = Lucide.AlarmClock,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.settings_long_sections_in_details),
        detail = stringResource(Res.string.settings_long_sections_in_details_detail),
        checked = settings.longSectionsInDetails,
        onCheckedChange = { on -> onUpdate { it.copy(longSectionsInDetails = on) } },
        icon = Lucide.PanelRight,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.settings_context_bar),
        detail = stringResource(Res.string.settings_context_bar_detail),
        checked = settings.showContextBar,
        onCheckedChange = { on -> onUpdate { it.copy(showContextBar = on) } },
        icon = Lucide.Gauge,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.settings_turn_stats),
        detail = stringResource(Res.string.settings_turn_stats_detail),
        checked = settings.replyTimingsFromGateway,
        onCheckedChange = { on -> onUpdate { it.copy(replyTimingsFromGateway = on) } },
        icon = Lucide.Timer,
    )
    if (!isDesktop) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.settings_hide_keyboard_after_send),
            detail = stringResource(Res.string.settings_hide_keyboard_after_send_detail),
            checked = settings.hideKeyboardAfterSend,
            onCheckedChange = { on -> onUpdate { it.copy(hideKeyboardAfterSend = on) } },
            icon = Lucide.KeyboardOff,
        )
        Divider()
        ChatSwipeLeftField(settings.chatSwipeLeft) { action -> onUpdate { it.copy(chatSwipeLeft = action) } }
    }
}

/** Settings › Swipe left in a chat: next unread, a new chat, or off. */
@Composable
private fun ChatSwipeLeftField(selected: ChatSwipeAction, onSelect: (ChatSwipeAction) -> Unit) {
    val heading = stringResource(Res.string.settings_chat_swipe_left)
    val detail = stringResource(Res.string.settings_chat_swipe_left_detail)
    if (!settingShown(heading, detail)) return
    val nextUnread = stringResource(Res.string.settings_chat_swipe_next_unread)
    val newChat = stringResource(Res.string.settings_chat_swipe_new_chat)
    val off = stringResource(Res.string.settings_chat_swipe_off)
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(heading, style = Theme[typography][body], color = Theme[colors][textColor])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        SegmentedControl(
            options = ChatSwipeAction.entries,
            selected = selected,
            onSelect = onSelect,
            optionLabel = {
                when (it) {
                    ChatSwipeAction.NextUnread -> nextUnread
                    ChatSwipeAction.NewChat -> newChat
                    ChatSwipeAction.DoNothing -> off
                }
            },
        )
    }
}
