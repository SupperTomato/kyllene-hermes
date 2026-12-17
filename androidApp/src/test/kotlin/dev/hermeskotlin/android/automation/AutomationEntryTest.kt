package dev.hermeskotlin.android.automation

import android.app.Application
import dev.hermeskotlin.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AutomationEntryTest {
    @Test
    fun everyWayInIsOffUntilItsSwitchIsOn() {
        assertTrue(automationEntryStates(AppSettings()).values.none { it })
        val on = automationEntryStates(AppSettings(automationAskBar = true))
        assertEquals(true, on[AutomationEntry.AskBar])
        assertEquals(false, on[AutomationEntry.HeadsetButton])
        assertEquals(false, on[AutomationEntry.SelectionMenu])
    }

    @Test
    fun theAskBarListensOnlyWhenToldVoice() {
        assertEquals(AskBarRequest("", listen = false), askBarRequest(null, null))
        assertEquals(AskBarRequest("Remind me", listen = true), askBarRequest(" Voice ", "Remind me"))
        // A typo opens a bar to type in, not a listening microphone.
        assertFalse(askBarRequest("voic", "x").listen)
        assertEquals("", askBarRequest("text", "   ").text)
    }
}
