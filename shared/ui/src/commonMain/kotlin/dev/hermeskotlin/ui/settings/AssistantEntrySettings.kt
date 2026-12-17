package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.AssistantLaunch
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Voice rows for the ways into the app by voice: what the phone's assistant gesture opens. Phone only;
 * each row ends with its own divider, so the section's next row follows as before.
 */
@Composable
internal fun AssistantEntrySettingsRows(
    settings: AppSettings,
    gatewayUrl: String,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
) {
    if (isDesktop) return
    Field(
        stringResource(Res.string.settings_assistant_launch),
        detail = when (settings.assistantLaunch) {
            AssistantLaunch.Panel -> stringResource(Res.string.settings_assistant_launch_panel)
            AssistantLaunch.VoiceChat -> stringResource(Res.string.settings_assistant_launch_voice)
        },
    ) {
        // The control takes its labels as a plain lambda, so the words are resolved first.
        val labels = AssistantLaunch.entries.associateWith { assistantLaunchLabel(it) }
        SegmentedControl(
            options = AssistantLaunch.entries,
            selected = settings.assistantLaunch,
            onSelect = { mode -> onUpdate { it.copy(assistantLaunch = mode) } },
            optionLabel = { labels.getValue(it) },
        )
    }
    Divider()
}

@Composable
private fun assistantLaunchLabel(mode: AssistantLaunch): String = stringResource(
    when (mode) {
        AssistantLaunch.Panel -> Res.string.settings_assistant_mode_panel
        AssistantLaunch.VoiceChat -> Res.string.settings_assistant_mode_voice
    },
)
