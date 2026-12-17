package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldCheck
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Round 2's chat transcript and composer settings, under the transcript's own rows: each row starts with its divider,
 * so the section reads as one list.
 */
@Composable
internal fun Transcript2SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_settings_approval_mode_button),
        detail = stringResource(Res.string.port2_settings_approval_mode_button_detail),
        checked = settings.approvalModeButton,
        onCheckedChange = { on -> onUpdate { it.copy(approvalModeButton = on) } },
        icon = Lucide.ShieldCheck,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_settings_prompt_rail),
        detail = stringResource(Res.string.port2_settings_prompt_rail_detail),
        checked = settings.promptNavigatorRail,
        onCheckedChange = { on -> onUpdate { it.copy(promptNavigatorRail = on) } },
        icon = Lucide.ListOrdered,
    )
    ApprovalHistoryRow()
}
