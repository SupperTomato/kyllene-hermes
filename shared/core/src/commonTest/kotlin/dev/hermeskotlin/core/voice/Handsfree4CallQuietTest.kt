package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** handsfree4's quiet notifications during a call: when Do Not Disturb is set, and what is put back. */
class Handsfree4CallQuietTest {
    @Test
    fun aCallQuietsOnlyWhenOnAllowedAndDoNotDisturbWasOff() {
        assertEquals(Handsfree4Dnd.Priority, Handsfree4CallQuiet.plan(enabled = true, granted = true, current = Handsfree4Dnd.Off))
        assertNull(Handsfree4CallQuiet.plan(enabled = false, granted = true, current = Handsfree4Dnd.Off))
        assertNull(Handsfree4CallQuiet.plan(enabled = true, granted = false, current = Handsfree4Dnd.Off))
        // The user's own Do Not Disturb is theirs: left alone, and so never put back by Luna.
        for (mode in listOf(Handsfree4Dnd.Priority, Handsfree4Dnd.Alarms, Handsfree4Dnd.Silence, Handsfree4Dnd.Unknown)) {
            assertNull(Handsfree4CallQuiet.plan(enabled = true, granted = true, current = mode))
        }
    }

    @Test
    fun theEndPutsBackWhatItReplacedUnlessTheUserChangedIt() {
        val mark = Handsfree4QuietMark(set = Handsfree4Dnd.Priority, previous = Handsfree4Dnd.Off)
        assertEquals(Handsfree4Dnd.Off, Handsfree4CallQuiet.restoreTo(mark, Handsfree4Dnd.Priority))
        assertNull(Handsfree4CallQuiet.restoreTo(mark, Handsfree4Dnd.Silence))
        assertNull(Handsfree4CallQuiet.restoreTo(mark, Handsfree4Dnd.Off))
        assertNull(Handsfree4CallQuiet.restoreTo(null, Handsfree4Dnd.Priority))
    }

    @Test
    fun quietIsWantedOnlyWithTheSwitchAndACall() {
        assertTrue(Handsfree4CallQuiet.wanted(enabled = true, callOn = true))
        assertFalse(Handsfree4CallQuiet.wanted(enabled = true, callOn = false))
        assertFalse(Handsfree4CallQuiet.wanted(enabled = false, callOn = true))
    }
}
