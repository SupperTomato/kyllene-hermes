package dev.hermeskotlin.ui.automation

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/** The text-selection picker and the Tasker action's settings, drawn to PNGs in build/magpie-snapshots to look at. */
class AutomationSnapshotTest {

    @Test
    fun theSelectionPickerDraws() {
        for (dark in listOf(false, true)) {
            val settings = AppSettings(theme = if (dark) ThemeMode.Dark else ThemeMode.Light)
            val file = magpieSnapshot("automation-selection-${if (dark) "dark" else "light"}", 412, 860, dark) {
                AutomationThemed(settings) {
                    SelectionAskCard(
                        selected = "The mitochondria is the powerhouse of the cell, producing most of its chemical energy.",
                        language = "English",
                        onPick = { _, _ -> },
                        onDismiss = {},
                    )
                }
            }
            assertTrue(file.length() > 0)
        }
    }

    @Test
    fun theTaskerSettingsDraw() {
        val file = magpieSnapshot("automation-tasker", 412, 980) {
            AutomationThemed(AppSettings(theme = ThemeMode.Light)) {
                TaskerActionContent(
                    host = "Tasker",
                    approved = false,
                    initial = TaskerActionForm(prompt = "What's on my calendar today?", timeoutSeconds = 90, speak = true),
                    onSave = {},
                    onCancel = {},
                )
            }
        }
        assertTrue(file.length() > 0)
    }
}
