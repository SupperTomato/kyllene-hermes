package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.PhoneApprovalGrants
import dev.hermeskotlin.core.phone.hasWriteConfirmation
import dev.hermeskotlin.core.phone.requiresPhoneToolPermission
import dev.hermeskotlin.core.settings.AppSettings

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhoneTools3IntentTest {
    private val tasker = "net.dinglisch.android.tasker.ACTION_TASK"

    private fun req(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): PhoneIntentRequest =
        PhoneIntentRules.parse(buildJsonObject(build))

    @Test
    fun aTaskerBroadcastIsReadWithItsExtras() {
        val r = req {
            put("kind", "broadcast"); put("action", tasker)
            putJsonObject("extras") { put("task_name", "Car mode"); put("count", 3); put("on", true); put("level", 0.5) }
        }
        assertTrue(r.broadcast)
        assertEquals(PhoneIntentExtra.Text("Car mode"), r.extras["task_name"])
        assertEquals(PhoneIntentExtra.Whole(3), r.extras["count"])
        assertEquals(PhoneIntentExtra.Flag(true), r.extras["on"])
        assertEquals(PhoneIntentExtra.Number(0.5), r.extras["level"])
        assertNull(PhoneIntentRules.refusal(r, listOf(tasker)))
        assertEquals(
            "Send a broadcast\nAction: $tasker\nApp: any app that takes it\nExtra task_name = “Car mode”\nExtra count = 3\nExtra on = true\nExtra level = 0.5",
            PhoneIntentRules.describe(r),
        )
    }

    @Test
    fun onlyAllowedActionsOrPackagesGo() {
        val view = req { put("action", "android.intent.action.VIEW"); put("data", "https://example.com/x"); put("package", "com.example.app") }
        assertNotNull(PhoneIntentRules.refusal(view, emptyList()))
        assertNull(PhoneIntentRules.refusal(view, listOf("com.example.app")))
        assertNotNull(PhoneIntentRules.refusal(view.copy(pkg = null), listOf("com.example.app")))
        assertNull(PhoneIntentRules.refusal(view, listOf(" android.intent.action.VIEW ")))
    }

    @Test
    fun dangerousOnesStayBlockedEvenWhenAllowed() {
        val everything = listOf("android.intent.action.DELETE", "android.settings.WIFI_SETTINGS", "android.intent.action.VIEW",
            "android.intent.action.CALL", "com.example.app", "io.github.suppertomato.luna", "android.intent.action.BOOT_COMPLETED")
        fun refused(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = assertNotNull(PhoneIntentRules.refusal(req(build), everything))
        refused { put("action", "android.intent.action.DELETE"); put("data", "package:com.example.app") }
        refused { put("action", "android.settings.WIFI_SETTINGS") }
        refused { put("action", "android.intent.action.CALL"); put("data", "tel:123") }
        refused { put("action", "android.intent.action.VIEW"); put("data", "intent://evil#Intent;end") }
        refused { put("action", "android.intent.action.VIEW"); put("data", "content://sms/inbox") }
        refused { put("action", "android.intent.action.VIEW"); put("data", "  file:///sdcard/x") }
        refused { put("action", "android.intent.action.VIEW"); put("data", "SMSTO:123") }
        refused { put("kind", "broadcast"); put("action", "android.intent.action.BOOT_COMPLETED") }
        refused { put("action", "android.intent.action.VIEW"); put("package", "io.github.suppertomato.luna") }
        refused { put("action", "android.intent.action.VIEW"); put("package", "io.github.suppertomato.luna.dev"); put("data", "https://x.test") }
    }

    @Test
    fun malformedRequestsAndEntriesAreTurnedDown() {
        assertFailsWith<PhoneToolException> { req { } }
        assertFailsWith<PhoneToolException> { req { put("action", "has space") } }
        assertFailsWith<PhoneToolException> { req { put("action", "a.b"); put("kind", "service") } }
        assertFailsWith<PhoneToolException> { req { put("action", "a.b"); put("component", ".Main") } }
        assertFailsWith<PhoneToolException> { req { put("action", "a.b"); putJsonObject("extras") { putJsonArray("x") { } } } }
        assertFailsWith<PhoneToolException> { req { put("action", "a.b"); put("data", "https://x.test/a b") } }
        assertFailsWith<PhoneToolException> { req { put("action", "a.b"); put("extras", JsonPrimitive("x")) } }
        assertEquals("com.example.app.Main", req { put("action", "a.b"); put("package", "com.example.app"); put("component", ".Main") }.component)
        assertEquals(tasker, PhoneIntentRules.entry("  $tasker "))
        assertNull(PhoneIntentRules.entry("tasker"))
        assertNull(PhoneIntentRules.entry("io.github.suppertomato.luna"))
        assertNull(PhoneIntentRules.entry("a b.c"))
    }

    @Test
    fun anIntentAsksEveryTimeAndNoTimedApprovalCoversIt() {
        assertTrue(PhoneTool.Intent.hasWriteConfirmation)
        assertTrue(PhoneTools3.alwaysAsks(PhoneTool.Intent))
        assertTrue(PhoneApprovalGrants.alwaysAsks(PhoneTool.Intent))
        // An old or hand-edited "don't ask" for it counts for nothing.
        val settings = AppSettings(phoneTools = true, phoneToolsOn = listOf("phone_intent"), phoneToolsAsk = mapOf("phone_intent" to false))
        assertTrue(settings.requiresPhoneToolPermission(PhoneTool.Intent))
    }
}
