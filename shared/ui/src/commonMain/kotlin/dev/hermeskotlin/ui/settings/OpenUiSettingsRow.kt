package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquareStack
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun OpenUiSettingsRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.uicards4_openui_title),
        detail = stringResource(Res.string.uicards4_openui_detail),
        checked = settings.uiCards4.openUiCards,
        onCheckedChange = { on -> onUpdate { it.copy(uiCards4 = it.uiCards4.copy(openUiCards = on)) } },
        icon = Lucide.SquareStack,
    )
}
