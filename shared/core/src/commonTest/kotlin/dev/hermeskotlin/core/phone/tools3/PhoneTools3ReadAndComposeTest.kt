package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.PhoneApprovalGrants
import dev.hermeskotlin.core.phone.access.PhoneDataGuard
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phone.hasWriteConfirmation
import dev.hermeskotlin.core.phone.requiresPhoneToolPermission
import dev.hermeskotlin.core.settings.AppSettings
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneTools3ReadAndComposeTest {

    @Test
    fun everyRound3ToolIsOffByDefaultAndHasAGrantOfItsOwn() {
        val all = AppSettings(phoneTools = true)
        for (tool in PhoneTools3.TOOLS) {
            assertTrue(tool !in all.enabledPhoneTools(), tool.id)
            assertEquals(tool, PhoneTools3.toolForGrant(PhoneTools3.grantFor(tool)!!))
        }
        // Eight tools; alarms Luna keeps and the reply tiles are choices, not tools.
        // The eight of phone-tools3, entry-automation3's settings tool, messages4's four, phonecontrol4's screen
        // control, phonetools4's board and five anti-theft tools.
        assertEquals(20, PhoneTools3.TOOLS.size)
        assertEquals(PhoneTools3.TOOLS.size, PhoneTools3.GRANTS.toSet().size)
    }

    @Test
    fun callsTextsEmailsIntentsAndScreenRecordingAskEveryTime() {
        for (tool in listOf(PhoneTool.Compose, PhoneTool.Intent, PhoneTool.ScreenRecord)) {
            assertTrue(tool.hasWriteConfirmation, tool.id)
            assertTrue(PhoneApprovalGrants.alwaysAsks(tool), tool.id)
            assertTrue(AppSettings(phoneToolsAsk = mapOf(tool.id to false)).requiresPhoneToolPermission(tool), tool.id)
        }
        // Reading photos and the call log asks first by default, and follows the user's approval switch.
        for (tool in listOf(PhoneTool.Photos, PhoneTool.CallLog)) {
            assertTrue(AppSettings().requiresPhoneToolPermission(tool))
            assertFalse(PhoneApprovalGrants.alwaysAsks(tool))
            assertFalse(AppSettings(phoneToolsAsk = mapOf(tool.id to false)).requiresPhoneToolPermission(tool))
        }
        assertFalse(PhoneTool.Wifi.hasWriteConfirmation)
    }

    @Test
    fun theCallLogPhotosAndWifiTurnThePhoneDataGuardOn() {
        val reads = PhoneDataGuard.READS
        assertTrue("phone_call_log" in reads && "phone_photos" in reads && "phone_wifi" in reads)
    }

    @Test
    fun aTextNeedsItsWholeBodyAndACallHasNone() {
        val sms = parseComposeArgs(buildJsonObject { put("kind", "sms"); put("to", "+44 20 7946 0000"); put("body", "Running late") })
        assertEquals(PhoneComposeRequest.Recipient.Number, sms.recipient)
        assertEquals("Running late", sms.body)
        assertEquals(PhoneComposeRequest.Recipient.Name, parseComposeArgs(buildJsonObject { put("kind", "call"); put("to", "Sam") }).recipient)
        assertEquals(PhoneComposeRequest.Recipient.Address, parseComposeArgs(buildJsonObject { put("kind", "email"); put("to", "a@example.com") }).recipient)
        assertFailsWith<PhoneToolException> { parseComposeArgs(buildJsonObject { put("kind", "sms"); put("to", "123") }) }
        assertFailsWith<PhoneToolException> { parseComposeArgs(buildJsonObject { put("kind", "call"); put("to", "123"); put("body", "hi") }) }
        assertFailsWith<PhoneToolException> { parseComposeArgs(buildJsonObject { put("kind", "sms"); put("to", "123"); put("body", "a\u202Eb") }) }
        assertFailsWith<PhoneToolException> { parseComposeArgs(buildJsonObject { put("kind", "fax"); put("to", "123") }) }
        assertFailsWith<PhoneToolException> { parseComposeArgs(buildJsonObject { put("kind", "sms"); put("to", "123"); put("body", "x".repeat(MAX_SMS + 1)) }) }
    }

    @Test
    fun aDirectTextIsSentOnlyOnceEveryPartSaysSo() {
        assertEquals(PhoneSmsOutcome.Sent, smsOutcome(2, listOf(true, true)))
        assertEquals(PhoneSmsOutcome.Unconfirmed, smsOutcome(2, listOf(true)))
        assertEquals(PhoneSmsOutcome.Failed, smsOutcome(2, listOf(true, false)))
        assertEquals(PhoneSmsOutcome.Unconfirmed, smsOutcome(1, emptyList()))
    }

    @Test
    fun photosAndCallLogArgumentsHaveLimits() {
        assertEquals(PhonePhotosRequest(5, false, 0), parsePhotosArgs(buildJsonObject { }))
        assertEquals(PhonePhotosRequest(3, true, 2), parsePhotosArgs(buildJsonObject { put("count", 3); put("screenshots", true); put("send", 2) }))
        assertFailsWith<PhoneToolException> { parsePhotosArgs(buildJsonObject { put("count", 2); put("send", 3) }) }
        assertFailsWith<PhoneToolException> { parsePhotosArgs(buildJsonObject { put("count", MAX_PHOTOS + 1) }) }
        assertEquals(800 to 600, photoPreviewSize(4000, 3000))
        assertEquals(640 to 480, photoPreviewSize(640, 480))

        val calls = parseCallLogArgs(buildJsonObject { put("type", "missed"); put("query", "Sam") })
        assertEquals(PhoneCallLogRequest.Type.Missed, calls.type)
        assertEquals(DEFAULT_CALL_HOURS, calls.hours)
        assertFailsWith<PhoneToolException> { parseCallLogArgs(buildJsonObject { put("type", "voicemail") }) }
        assertFailsWith<PhoneToolException> { parseCallLogArgs(buildJsonObject { put("hours", MAX_CALL_HOURS + 1) }) }
        assertTrue(callMatches("sam", "+1 555 0100", "Sam Lee"))
        assertTrue(callMatches("5550100", "+1 (555) 0100", null))
        assertFalse(callMatches("55", "+1 555 0100", null))
    }

    @Test
    fun wifiDetailsAndScreenRecordingArguments() {
        assertEquals(6, PhoneWifi.channel(2437))
        assertEquals(36, PhoneWifi.channel(5180))
        assertEquals("5 GHz", PhoneWifi.band(5180))
        assertEquals("WPA3", PhoneWifi.security("[RSN-SAE-CCMP][ESS]"))
        assertEquals("WPA2", PhoneWifi.security("[WPA2-PSK-CCMP][ESS]"))
        assertEquals("open", PhoneWifi.security("[ESS]"))
        assertEquals(null, PhoneWifi.ssid("<unknown ssid>"))
        assertEquals("Home", PhoneWifi.ssid("\"Home\""))
        assertEquals(PhoneScreenRecordRequest(10, true), parseScreenRecordArgs(buildJsonObject { }))
        assertFailsWith<PhoneToolException> { parseScreenRecordArgs(buildJsonObject { put("seconds", MAX_SCREEN_SECONDS + 1) }) }
    }
}
