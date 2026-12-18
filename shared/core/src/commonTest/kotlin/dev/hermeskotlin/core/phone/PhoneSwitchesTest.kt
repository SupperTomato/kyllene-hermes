package dev.hermeskotlin.core.phone

import dev.hermeskotlin.core.settings.AppSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneSwitchesTest {

    @Test
    fun nothingIsOnUntilTurnedOn() {
        val fresh = AppSettings()
        assertTrue(fresh.enabledPhoneTools().isEmpty())
        assertFalse(fresh.ringsForAnswers)
    }

    @Test
    fun ringingNeedsItsOwnSwitchAndTheOneForAll() {
        assertFalse(AppSettings(phoneTools = true).ringsForAnswers)
        // Its own switch on, the one for all of them off: nothing rings, as no tool works.
        assertFalse(AppSettings(phoneRings = true).ringsForAnswers)
        assertTrue(AppSettings(phoneTools = true, phoneRings = true).ringsForAnswers)
    }

    @Test
    fun ringingIsNoToolTheGatewayHears() {
        // The phone rings by itself: the gateway is never told about it, and it doesn't count as a tool.
        val on = AppSettings(phoneTools = true, phoneRings = true, phoneToolsOn = listOf(PhoneTool.Battery.id))
        assertEquals(setOf(PhoneTool.Battery), on.enabledPhoneTools())
    }
    @Test
    fun permissionDefaultsKeepExistingConfirmingToolsOn() {
        val defaults = AppSettings()
        val changes = setOf(
            PhoneTool.Sound, PhoneTool.Alarms, PhoneTool.Open, PhoneTool.Clipboard, PhoneTool.Geofences, PhoneTool.Calendar,
            // Health logs entries since round 3 (HealthConnectLog), asked first.
            PhoneTool.Music, PhoneTool.Camera, PhoneTool.Record, PhoneTool.Health,
            // Round 3's tools that ask (tools3/PhoneTools3.kt).
            PhoneTool.Intent, PhoneTool.Photos, PhoneTool.CallLog, PhoneTool.Compose, PhoneTool.ScreenRecord,
            // Round 3's settings tool (entry3).
            PhoneTool.LunaSettings,
            // Round 4's (messages4): texts, notifications and watch rules ask first; a code's reveal asks every time.
            PhoneTool.Messages, PhoneTool.Notifications, PhoneTool.Watch, PhoneTool.OtpReveal,
            // Round 4's screen control (phonecontrol4): every session asks.
            PhoneTool.Control,
            // Round 4's anti-theft tools (phonetools4) ask first until the user turns that off.
            PhoneTool.TheftPhotos, PhoneTool.TheftLocation, PhoneTool.TheftAudio, PhoneTool.TheftLock, PhoneTool.TheftResponse,
        )
        for (tool in PhoneTool.entries) {
            assertEquals(tool in changes, defaults.requiresPhoneToolPermission(tool), tool.id)
        }
    }

    @Test
    fun onlyExistingWriteToolsCanOverridePermissionWithoutGrantingUse() {
        for (tool in PhoneTool.entries) {
            val ask = AppSettings(phoneToolsAsk = mapOf(tool.id to true))
            val asks = setOf(
                PhoneTool.Sound, PhoneTool.Alarms, PhoneTool.Open, PhoneTool.Clipboard, PhoneTool.Geofences, PhoneTool.Calendar,
                PhoneTool.Music, PhoneTool.Camera, PhoneTool.Record, PhoneTool.Health,
                PhoneTool.Intent, PhoneTool.Photos, PhoneTool.CallLog, PhoneTool.Compose, PhoneTool.ScreenRecord,
                PhoneTool.LunaSettings,
                PhoneTool.Messages, PhoneTool.Notifications, PhoneTool.Watch, PhoneTool.OtpReveal,
                PhoneTool.Control,
                PhoneTool.TheftPhotos, PhoneTool.TheftLocation, PhoneTool.TheftAudio, PhoneTool.TheftLock, PhoneTool.TheftResponse,
            )
            assertEquals(tool in asks, ask.requiresPhoneToolPermission(tool), tool.id)
            assertTrue(ask.enabledPhoneTools().isEmpty())
            // Intents, calls/texts/emails and screen recording ask every time: "don't ask" counts for nothing there.
            val always = tool in setOf(PhoneTool.Intent, PhoneTool.Compose, PhoneTool.ScreenRecord, PhoneTool.LunaSettings, PhoneTool.OtpReveal, PhoneTool.Control)
            assertEquals(always, ask.copy(phoneToolsAsk = mapOf(tool.id to false)).requiresPhoneToolPermission(tool), tool.id)
        }
    }

    @Test
    fun approvalChangesOnlyForAnEnabledToolThatHasOne() {
        val on = AppSettings(phoneTools = true, phoneToolsOn = listOf(PhoneTool.Calendar.id, PhoneTool.Battery.id))
        assertEquals(mapOf(PhoneTool.Calendar.id to false), on.withPhoneToolApproval(PhoneTool.Calendar, false).phoneToolsAsk)
        // Nothing to approve on a read-only tool, and a tool that's off keeps its last choice.
        assertEquals(on, on.withPhoneToolApproval(PhoneTool.Battery, false))
        assertEquals(on, on.withPhoneToolApproval(PhoneTool.Open, false))
        // With the master switch off, no tool is on.
        assertEquals(on.copy(phoneTools = false), on.copy(phoneTools = false).withPhoneToolApproval(PhoneTool.Calendar, false))
    }

}
