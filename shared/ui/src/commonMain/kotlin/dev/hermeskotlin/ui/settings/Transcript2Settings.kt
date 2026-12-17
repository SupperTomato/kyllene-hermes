package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.AppSettings

/**
 * Round 2's chat transcript and composer settings, under the transcript's own rows: each row starts with its divider,
 * so the section reads as one list.
 */
@Composable
internal fun Transcript2SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    ApprovalHistoryRow()
}
