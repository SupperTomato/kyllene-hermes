package dev.hermeskotlin.ui.eink4

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.ChevronsUpDown
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Appearance › E Ink: the black-and-white look for E Ink screens, off unless picked, and on a phone the
 * volume keys turning pages while it's on. Each row says what it changes and that it's switched off here.
 */
@Composable
internal fun EInk4SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val e = settings.eInk4
    SwitchRow(
        title = stringResource(Res.string.eink4_look),
        detail = stringResource(Res.string.eink4_look_detail),
        checked = e.enabled,
        onCheckedChange = { on -> onUpdate { it.copy(eInk4 = it.eInk4.copy(enabled = on)) } },
        icon = Lucide.BookOpen,
    )
    if (!isDesktop) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.eink4_paging),
            detail = stringResource(Res.string.eink4_paging_detail),
            checked = e.volumePaging,
            onCheckedChange = { on -> onUpdate { it.copy(eInk4 = it.eInk4.copy(volumePaging = on)) } },
            icon = Lucide.ChevronsUpDown,
            enabled = e.enabled,
        )
    }
}
