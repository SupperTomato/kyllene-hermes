package dev.hermeskotlin.ui.chatnav4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.FolderClosed
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.GalleryVerticalEnd
import com.composables.icons.lucide.Hand
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Smile
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chats › Chat list › Getting around chats (chatnav4). Each row starts with its divider but the first.
 */
@Composable
internal fun ChatNav4SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val nav = settings.chatNav4
    SwitchRow(
        title = stringResource(Res.string.port4_chatnav4_recents_setting),
        detail = stringResource(Res.string.port4_chatnav4_recents_setting_detail),
        checked = nav.recentsGestures,
        onCheckedChange = { on -> onUpdate { it.copy(chatNav4 = it.chatNav4.copy(recentsGestures = on)) } },
        icon = Lucide.Hand,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_chatnav4_sticky_setting),
        detail = stringResource(Res.string.port4_chatnav4_sticky_setting_detail),
        checked = nav.stickyPrompt,
        onCheckedChange = { on -> onUpdate { it.copy(chatNav4 = it.chatNav4.copy(stickyPrompt = on)) } },
        icon = Lucide.Pin,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_chatnav4_rail_setting),
        detail = stringResource(Res.string.port4_chatnav4_rail_setting_detail),
        checked = nav.timelineRail,
        onCheckedChange = { on -> onUpdate { it.copy(chatNav4 = it.chatNav4.copy(timelineRail = on)) } },
        icon = Lucide.GalleryVerticalEnd,
    )
}
