package dev.hermeskotlin.core.phonetools4

import dev.hermeskotlin.core.approvals3.EmergencyStop
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import dev.hermeskotlin.core.phone.access.PhoneAccessGate
import dev.hermeskotlin.core.phone.access.PhoneActivity
import dev.hermeskotlin.core.phone.access.PhoneActivityLog
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhoneCallRecordTest {

    @Test
    fun whatWasAskedPutsTheActionFirstAndKeepsTheRestShort() {
        val args = buildJsonObject {
            put("minute", 30)
            put("action", "set")
            put("hour", 7)
            put("label", "Train to fixture.example")
            put("days", JsonArray(listOf(JsonPrimitive("mon"), JsonPrimitive("tue"))))
            put("vibrate", true)
        }
        assertEquals("set days=[2] hour=7 label=Train to fixture.example minute=30 vibrate=true", PhoneCallRecord.asked(args))
    }

    @Test
    fun freeTextAndSecretsAreNeverKept() {
        val args = buildJsonObject {
            put("action", "draft")
            put("to", "+15550100")
            put("text", "Meet me at the back door, the code is 4471")
            put("purpose", "bank sign-in")
            put("query", "doctor")
            put("lines", JsonArray(listOf(JsonPrimitive("private line"))))
        }
        val asked = PhoneCallRecord.asked(args)!!
        assertEquals("draft lines=… purpose=… query=… text=… to=+15550100", asked)
        for (word in listOf("back door", "4471", "bank", "doctor", "private line")) assertFalse(word in asked, word)
    }

    @Test
    fun valuesAreCleanedAndCutShort() {
        val args = buildJsonObject {
            put("url", "https://fixture.example/" + "a".repeat(100))
            put("label", "two\nlines\u202Eevil\u0007")
        }
        val asked = PhoneCallRecord.asked(args)!!
        assertEquals("label=two linesevil url=https://fixture.example/aaaaaaaaaaaaaaa…", asked)
        assertNull(PhoneCallRecord.asked(buildJsonObject { }))
    }

    @Test
    fun theWholeLineIsCapped() {
        val args = buildJsonObject { repeat(20) { put("k$it", "v".repeat(30)) } }
        val asked = PhoneCallRecord.asked(args)!!
        assertEquals(PhoneCallRecord.MAX_ASKED, asked.length)
        assertTrue(asked.endsWith("…"))
    }

    @Test
    fun whoHeldARefusedCallBack() {
        val user = PhoneActivity.RefusedBy.User
        val setting = PhoneActivity.RefusedBy.Setting
        assertEquals(user, PhoneCallRecord.refusedBy(false, "The user said no on the phone."))
        assertEquals(user, PhoneCallRecord.refusedBy(false, "The user cancelled it on the phone."))
        assertEquals(setting, PhoneCallRecord.refusedBy(false, PhoneToolsBridge.SWITCHED_OFF))
        assertEquals(setting, PhoneCallRecord.refusedBy(false, PhoneAccessGate.NOT_FOR_AGENT))
        assertEquals(setting, PhoneCallRecord.refusedBy(false, EmergencyStop.REFUSAL))
        assertEquals(setting, PhoneCallRecord.refusedBy(false, "Luna may not use the camera; the user can allow it in Settings › Phone tools."))
        assertEquals(setting, PhoneCallRecord.refusedBy(false, "Luna isn't allowed to read the contacts."))
        // Ran, or failed for another reason: nobody refused it.
        assertNull(PhoneCallRecord.refusedBy(true, null))
        assertNull(PhoneCallRecord.refusedBy(false, PhoneToolsBridge.TOO_LONG))
        assertNull(PhoneCallRecord.refusedBy(false, "The phone has no camera."))
    }

    @Test
    fun aRefusalIsWrittenAsRefusedWithWhoAndWhatWasAsked() = runTest {
        val log = PhoneActivityLog(InMemoryKeyValueStore(), backgroundScope) { NOW }
        log.loaded.first { it }
        PhoneCallRecord.write(log, "phone_alarm", buildJsonObject { put("action", "set"); put("hour", 7) }, "default", true, null)
        PhoneCallRecord.write(log, "phone_camera", buildJsonObject { put("front", true) }, null, false, "The user said no on the phone.")
        // "may not" was a failure to outcomeOf; the record knows a setting held it back.
        PhoneCallRecord.write(log, "phone_record_audio", null, null, false, "Luna may not use the microphone.")
        PhoneCallRecord.write(log, "phone_battery", null, null, false, "The phone didn't say how its battery is.")
        val (failed, mic, camera, alarm) = log.value.value
        assertEquals(PhoneActivity.Outcome.Done, alarm.outcome)
        assertEquals("set hour=7", alarm.asked)
        assertEquals("default", alarm.profile)
        assertNull(alarm.refusedBy)
        assertEquals(PhoneActivity.Outcome.Refused, camera.outcome)
        assertEquals(PhoneActivity.RefusedBy.User, camera.refusedBy)
        assertEquals("front=true", camera.asked)
        assertEquals(PhoneActivity.Outcome.Refused, mic.outcome)
        assertEquals(PhoneActivity.RefusedBy.Setting, mic.refusedBy)
        assertEquals(PhoneActivity.Outcome.Failed, failed.outcome)
        val csv = PhoneActivityLog.csv(log.value.value)
        assertTrue(csv.startsWith("time,what,agent,path,outcome,reason,asked,refused_by\n"))
        assertTrue(",front=true,user\n" in csv, csv)
    }

    @Test
    fun theRecordIsCappedInSizeAndAge() = runTest {
        var now = NOW
        val log = PhoneActivityLog(InMemoryKeyValueStore(), backgroundScope) { now }
        log.loaded.first { it }
        repeat(PhoneActivityLog.MAX + 7) { PhoneCallRecord.write(log, "phone_battery", null, null, true, null) }
        assertEquals(PhoneActivityLog.MAX, log.value.value.size)
        // Ninety days on, the next call clears every older one.
        now += PhoneActivityLog.MAX_AGE_MS + 1
        PhoneCallRecord.write(log, "phone_network", null, null, true, null)
        assertEquals(listOf("phone_network"), log.value.value.map { it.what })
    }

    @Test
    fun oldEntriesGoWhenTheStoredCopyIsRead() = runTest {
        val store = InMemoryKeyValueStore()
        val first = PhoneActivityLog(store, backgroundScope) { NOW }
        first.loaded.first { it }
        first.record("phone_battery", PhoneActivity.Outcome.Done)
        withTimeout(10_000) { while (store.get(KEY)?.contains("phone_battery") != true) yield() }
        val later = PhoneActivityLog(store, backgroundScope) { NOW + PhoneActivityLog.MAX_AGE_MS + 1 }
        later.loaded.first { it }
        withTimeout(10_000) { while (later.value.value.isNotEmpty()) yield() }
        withTimeout(10_000) { while (store.get(KEY)?.contains("phone_battery") != false) yield() }
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val KEY = "phone.access.log.v1"
    }
}
