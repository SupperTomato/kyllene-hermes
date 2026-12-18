package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.composer4.Composer4Settings
import dev.hermeskotlin.core.composer4.DeskGlance
import dev.hermeskotlin.core.look4.LOOK4_DEFAULT_SLOTS
import dev.hermeskotlin.core.look4.Look4Settings
import dev.hermeskotlin.core.look4.Look4Slots
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.bedside.BedsideMood
import dev.hermeskotlin.ui.bedside.BedsideTime
import dev.hermeskotlin.ui.bedside.BedsideView
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.settings.LocalLunaSettingsLook
import dev.hermeskotlin.ui.settings.LunaGroup
import androidx.compose.runtime.CompositionLocalProvider
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The desk screen: when its night is, and how it looks with Hermes's glance. Invented data. */
class DeskScreenTest {

    @Test
    fun withoutTheScheduleNightIsBedsideModesHours() {
        val plain = AppSettings()
        assertTrue(deskScreenNight(plain, 22 * 60))
        assertTrue(deskScreenNight(plain, 3 * 60))
        assertFalse(deskScreenNight(plain, 7 * 60))
        assertFalse(deskScreenNight(plain, 21 * 60 + 59))
    }

    @Test
    fun withTheScheduleNightIsItsNightPart() {
        val slots = LOOK4_DEFAULT_SLOTS.map { if (it.id == Look4Slots.NIGHT) it.copy(startMinute = 20 * 60 + 30) else if (it.id == Look4Slots.MORNING) it.copy(startMinute = 6 * 60) else it }
        val s = AppSettings(look4 = Look4Settings(schedule = true, slots = slots))
        assertTrue(deskScreenNight(s, 20 * 60 + 30))
        assertTrue(deskScreenNight(s, 5 * 60 + 59))
        assertFalse(deskScreenNight(s, 6 * 60))
        assertFalse(deskScreenNight(s, 20 * 60 + 29))
        // Off again: bedside mode's hours.
        assertFalse(deskScreenNight(s.copy(look4 = s.look4.copy(schedule = false)), 21 * 60))
    }

    @Test
    fun theDeskScreenAndItsSettings() {
        val glance = DeskGlance("Dentist", "tomorrow 09:30", 4)
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            magpieLunaSnapshot("composer4-desk-$mode", 412, 760, dark) {
                BedsideView(BedsideTime(21, "21:47", "Thursday 17 December"), BedsideMood.Idle, dim = false, onTalk = {}, onClose = {}, glance = glance)
            }
            magpieLunaSnapshot("composer4-desk-dim-$mode", 412, 760, dark) {
                BedsideView(BedsideTime(23, "23:12", "Thursday 17 December"), BedsideMood.Night, dim = true, onTalk = {}, onClose = {}, glance = DeskGlance(null, null, 0))
            }
            magpieLunaSnapshot("composer4-desk-cover-$mode", 340, 350, dark) {
                BedsideView(BedsideTime(21, "21:47", "Thursday 17 December"), BedsideMood.Idle, dim = false, onTalk = {}, onClose = {}, glance = glance)
            }
            for ((name, w, h) in listOf(Triple("phone", 412, 620), Triple("cover", 340, 620))) {
                magpieLunaSnapshot("composer4-desk-settings-$name-$mode", w, h, dark) {
                    CompositionLocalProvider(LocalLunaSettingsLook provides true) {
                        LunaGroup("Bedside mode", Modifier.padding(12.dp)) {
                            DeskScreenSettingsRows(AppSettings(composer4 = Composer4Settings(deskGlance = true))) {}
                        }
                    }
                }
            }
        }
    }
}
