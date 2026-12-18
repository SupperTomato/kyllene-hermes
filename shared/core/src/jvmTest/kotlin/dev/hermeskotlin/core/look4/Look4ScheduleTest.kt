package dev.hermeskotlin.core.look4

import dev.hermeskotlin.core.settings.*
import kotlin.test.*

class Look4ScheduleTest {
    private val saved = LOOK4_DEFAULT_SLOTS.map { Appearance3SavedTheme(it.id, it.id, accent = it.id) }
    private val enabled = AppSettings(appearance3 = Appearance3Settings(savedThemes = saved), look4 = Look4Settings(
        schedule = true,
        slots = LOOK4_DEFAULT_SLOTS.map { it.copy(themeId = it.id) },
    ))

    @Test fun waitsUntilTurnEndsAndAppliesOnlyOncePerPart() {
        assertNull(look4ScheduleStep(enabled, 18 * 60, 10, busy = true))
        val switched = assertNotNull(look4ScheduleStep(enabled, 18 * 60, 10, busy = false))
        assertEquals(Look4Slots.EVENING, switched.accent)
        val manual = switched.copy(accent = "Gold")
        assertNull(look4ScheduleStep(manual, 18 * 60 + 10, 10, busy = false))
        assertEquals(Look4Slots.NIGHT, look4ScheduleStep(manual, 22 * 60, 10, busy = false)?.accent)
    }

    @Test fun wrapsMidnightAndSkipsDeletedLooks() {
        val night = assertNotNull(look4ScheduleStep(enabled, 23 * 60, 10, busy = false))
        assertNull(look4ScheduleStep(night, 0, 11, busy = false))
        val removed = enabled.copy(appearance3 = Appearance3Settings(savedThemes = saved.dropLast(1)))
        assertEquals(Look4Slots.EVENING, look4ScheduleStep(removed, 0, 11, busy = false)?.accent)
    }

    @Test fun defaultAndEInkLeaveThemeAlone() {
        assertNull(look4ScheduleStep(AppSettings(), 100, 10, busy = false))
        assertNull(look4ScheduleStep(enabled.copy(eInk4 = EInk4Settings(enabled = true)), 100, 10, busy = false))
    }
}
