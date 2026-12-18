package dev.hermeskotlin.ui.look4

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.core.look4.*
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.settings.LunaGroup
import dev.hermeskotlin.ui.settings.LocalLunaSettingsLook
import kotlin.test.Test

class Look4ScheduleSnapshotsTest {
    @Test fun scheduleRows() {
        val settings = AppSettings(
            look4 = Look4Settings(schedule = true, slots = LOOK4_DEFAULT_SLOTS.map { it.copy(themeId = it.id) }),
            appearance3 = Appearance3Settings(savedThemes = listOf(
                Appearance3SavedTheme(Look4Slots.MORNING, "Sunrise"),
                Appearance3SavedTheme(Look4Slots.EVENING, "Twilight"),
                Appearance3SavedTheme(Look4Slots.NIGHT, "Starlight"),
            )),
        )
        for (dark in listOf(false, true)) for (cover in listOf(false, true)) {
            magpieLunaSnapshot("look4-schedule-$dark-$cover", if (cover) 340 else 412, if (cover) 350 else 540, dark) {
                CompositionLocalProvider(LocalLunaSettingsLook provides true) {
                    LunaGroup("Theme schedule", Modifier.padding(12.dp)) { Look4ScheduleRows(settings) {} }
                }
            }
            magpieLunaSnapshot("look4-schedule-time-$dark-$cover", if (cover) 340 else 412, if (cover) 350 else 540, dark) {
                Look4ScheduleTime("Morning", 420, {}, {})
            }
        }
    }
}
