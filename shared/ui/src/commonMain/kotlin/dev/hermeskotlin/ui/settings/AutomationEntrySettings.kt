package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Headphones
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareText
import com.composables.icons.lucide.TextSelect
import com.composables.icons.lucide.Workflow
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Phone rows for the ways in for automations (phone only), each off until turned on, since each lets
 * something outside Herald start it: the headset's voice-command button, "Ask Hermes" in the text-selection menu, the
 * ask bar other apps may open, and Tasker's action, which sends without the user seeing it.
 */
@Composable
internal fun AutomationEntrySettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (isDesktop) return
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_automation_headset),
        detail = stringResource(Res.string.port2_automation_headset_detail),
        checked = settings.automationHeadsetButton,
        onCheckedChange = { on -> onUpdate { it.copy(automationHeadsetButton = on) } },
        icon = Lucide.Headphones,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_automation_selection),
        detail = stringResource(Res.string.port2_automation_selection_detail),
        checked = settings.automationSelectionMenu,
        onCheckedChange = { on -> onUpdate { it.copy(automationSelectionMenu = on) } },
        icon = Lucide.TextSelect,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_automation_ask_bar),
        detail = stringResource(Res.string.port2_automation_ask_bar_detail),
        checked = settings.automationAskBar,
        onCheckedChange = { on -> onUpdate { it.copy(automationAskBar = on) } },
        icon = Lucide.MessageSquareText,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_automation_tasker),
        detail = stringResource(Res.string.port2_automation_tasker_detail),
        checked = settings.automationTasker,
        onCheckedChange = { on -> onUpdate { it.copy(automationTasker = on) } },
        icon = Lucide.Workflow,
    )
}
