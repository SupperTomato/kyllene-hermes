package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.PhoneAccessOps
import dev.hermeskotlin.core.phone.access.PhoneAgentAccess
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phone.hasWriteConfirmation
import dev.hermeskotlin.core.settings.AppSettings
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneTools3MediaTest {

    @Test
    fun theMediaActionIsReadAndTogglesWhenLeftOut() {
        assertEquals(PhoneMediaAction.Toggle, parseMediaArgs(buildJsonObject { }))
        assertEquals(PhoneMediaAction.Next, parseMediaArgs(buildJsonObject { put("action", "next") }))
        assertEquals(PhoneMediaAction.Pause, parseMediaArgs(buildJsonObject { put("action", " PAUSE ") }))
        assertEquals(PhoneMediaAction.Status, parseMediaArgs(buildJsonObject { put("action", "status") }))
        assertFailsWith<PhoneToolException> { parseMediaArgs(buildJsonObject { put("action", "louder") }) }
        assertFailsWith<PhoneToolException> { parseMediaArgs(buildJsonObject { put("action", JsonPrimitive(3)) }) }
    }

    @Test
    fun mediaIsOffUntilSwitchedOnAndNeverAsks() {
        assertTrue(PhoneTool.Media !in AppSettings().enabledPhoneTools())
        assertTrue(PhoneTool.Media !in AppSettings(phoneTools = false, phoneToolsOn = listOf("phone_media")).enabledPhoneTools())
        assertTrue(PhoneTool.Media in AppSettings(phoneTools = true, phoneToolsOn = listOf("phone_media")).enabledPhoneTools())
        assertFalse(PhoneTool.Media.hasWriteConfirmation)
        assertEquals(PhoneTool.Media, PhoneTool.byId("phone_media"))
    }

    @Test
    fun anAgentSetUpOnThePhoneGetsARound3ToolOnlyWhenGivenIt() {
        val grant = PhoneTools3.grantFor(PhoneTool.Media)!!
        assertEquals("kyllene.media", grant)
        assertEquals(setOf(grant), PhoneAccessOps.grantsFor(PhoneTool.Media))
        assertFalse(PhoneAgentAccess("work").allowsHeraldPushTool(PhoneTool.Media))
        assertTrue(PhoneAgentAccess("work", grants = setOf(grant)).allowsHeraldPushTool(PhoneTool.Media))
        assertEquals(PhoneTool.Media, PhoneTools3.toolForGrant(grant))
    }

    @Test
    fun theConnectorNeverHearsOfARound3Grant() {
        val agent = PhoneAgentAccess("work", grants = setOf(PhoneTools3.grantFor(PhoneTool.Media)!!, PhoneAccessOps.LOCATION_READ))
        val all = PhoneTool.entries.toSet()
        assertEquals(setOf(PhoneAccessOps.LOCATION_READ), agent.effectiveGrants(all))
        assertEquals(listOf(PhoneAccessOps.LOCATION_READ), agent.registration("Phone", "t".repeat(40), all).grants)
    }
}
