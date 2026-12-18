package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.ListTree
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pin
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Replies4Settings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chat, reply rendering of round 4 (replies4): sortable tables, the pinned first column, JSON as a tree, and
 * reply formats (added with them). Each row starts with its divider.
 */
@Composable
internal fun Replies4SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val r = settings.replies4
    fun set(change: (Replies4Settings) -> Replies4Settings) = onUpdate { it.copy(replies4 = change(it.replies4)) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.replies4_settings_tables),
        detail = stringResource(Res.string.replies4_settings_tables_detail),
        checked = r.sortableTables,
        onCheckedChange = { on -> set { it.copy(sortableTables = on) } },
        icon = Lucide.ArrowUpDown,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.replies4_settings_pin),
        detail = stringResource(Res.string.replies4_settings_pin_detail),
        checked = r.pinFirstColumn,
        onCheckedChange = { on -> set { it.copy(pinFirstColumn = on) } },
        icon = Lucide.Pin,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.replies4_settings_json),
        detail = stringResource(Res.string.replies4_settings_json_detail),
        checked = r.jsonTree,
        onCheckedChange = { on -> set { it.copy(jsonTree = on) } },
        icon = Lucide.ListTree,
    )
}
