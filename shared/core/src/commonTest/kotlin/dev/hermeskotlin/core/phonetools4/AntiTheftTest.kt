package dev.hermeskotlin.core.phonetools4

import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.PhoneActivity
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phone.requiresPhoneToolPermission
import dev.hermeskotlin.core.phone.tools3.PhoneTools3
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AntiTheftTest {
    private var now = 1_800_000_000_000L

    private fun code(c: String?): JsonObject = buildJsonObject { c?.let { put("code", it) } }

    @Test
    fun everythingStartsOffAndEachToolIsItsOwnPhoneTool() {
        val defaults = AppSettings()
        assertFalse(defaults.phoneTools4.theftArmed)
        assertFalse(defaults.phoneTools4.theftSimWatch)
        assertTrue(defaults.enabledPhoneTools().none { it in THEFT_TOOLS })
        for (tool in THEFT_TOOLS) {
            assertTrue(tool in PhoneTools3.TOOLS, tool.id)
            assertEquals(PhoneTools3.GRANT_PREFIX + tool.id.removePrefix("phone_"), PhoneTools3.grantFor(tool))
            // Asks first by default; the user may turn that off for a lost phone, so it isn't "always asks".
            assertTrue(PhoneTools3.confirms(tool), tool.id)
            assertFalse(PhoneTools3.alwaysAsks(tool), tool.id)
            val on = AppSettings(phoneTools = true, phoneToolsOn = listOf(tool.id))
            assertTrue(on.requiresPhoneToolPermission(tool), tool.id)
            assertFalse(on.copy(phoneToolsAsk = mapOf(tool.id to false)).requiresPhoneToolPermission(tool), tool.id)
        }
        assertEquals(5, THEFT_TOOLS.size)
        assertEquals(PhoneTool.TheftPhotos, PhoneTool.byId("phone_theft_photos"))
    }

    @Test
    fun nothingActsUntilArmedWithTheRightCode() = runTest {
        val store = AntiTheftStore(InMemoryKeyValueStore(), backgroundScope) { now }
        val armed = PhoneTools4Settings(theftArmed = true)
        // Not armed, or armed with no code set: refused.
        assertEquals(AntiTheftStore.NOT_ARMED, antiTheftRefusal(PhoneTools4Settings(), store, code("tulip-42")))
        assertEquals(AntiTheftStore.NOT_ARMED, antiTheftRefusal(armed, store, code("tulip-42")))
        assertFalse(store.setCode("short"))
        assertTrue(store.setCode("  tulip-42 "))
        assertEquals(AntiTheftStore.NOT_ARMED, antiTheftRefusal(null, store, code("tulip-42")))
        assertEquals(AntiTheftStore.NO_CODE, antiTheftRefusal(armed, store, code(null)))
        assertEquals(AntiTheftStore.WRONG_CODE, antiTheftRefusal(armed, store, code("tulip-43")))
        assertNull(antiTheftRefusal(armed, store, code("tulip-42")))
        assertNull(antiTheftRefusal(armed, store, code(" tulip-42 ")))
        // Only a salted hash is kept.
        val s = store.state()
        assertFalse("tulip" in s.codeHash || "tulip" in s.codeSalt)
        assertEquals(64, s.codeHash.length)
        // The record files these refusals under a setting.
        for (why in listOf(AntiTheftStore.NOT_ARMED, AntiTheftStore.NO_CODE, AntiTheftStore.WRONG_CODE, AntiTheftStore.LOCKED_OUT)) {
            assertEquals(PhoneActivity.RefusedBy.Setting, PhoneCallRecord.refusedBy(false, why), why)
        }
    }

    @Test
    fun fiveWrongCodesInAnHourLockEveryCodeOut() = runTest {
        val store = AntiTheftStore(InMemoryKeyValueStore(), backgroundScope) { now }
        val armed = PhoneTools4Settings(theftArmed = true)
        store.setCode("tulip-42")
        repeat(AntiTheftStore.MAX_WRONG - 1) { assertEquals(AntiTheftStore.WRONG_CODE, antiTheftRefusal(armed, store, code("guess$it"))) }
        assertEquals(AntiTheftStore.NO_CODE, antiTheftRefusal(armed, store, code("")))
        assertEquals(AntiTheftStore.LOCKED_OUT, antiTheftRefusal(armed, store, code("tulip-42")))
        assertEquals(AntiTheftStore.MAX_WRONG, store.state().events.count { it.kind == TheftEvent.Kind.WrongCode })
        now += AntiTheftStore.HOUR_MS + 1
        assertNull(antiTheftRefusal(armed, store, code("tulip-42")))
        // A new code clears the count.
        repeat(2) { antiTheftRefusal(armed, store, code("nope")) }
        store.setCode("lilac-77")
        assertTrue(store.state().wrongAt.isEmpty())
    }

    @Test
    fun theTrailRunsForItsHoursAndKeepsAWeek() = runTest {
        val store = AntiTheftStore(InMemoryKeyValueStore(), backgroundScope) { now }
        store.state()
        assertFalse(store.trailRunning())
        store.startTrail(2)
        assertTrue(store.trailRunning())
        repeat(AntiTheftStore.MAX_POINTS + 5) { store.addPoint(TrailPoint(now, 47.5, 19.04, 12f)) }
        assertEquals(AntiTheftStore.MAX_POINTS, store.state().trail.size)
        now += 2 * AntiTheftStore.HOUR_MS + 1
        assertFalse(store.trailRunning())
        now += AntiTheftStore.TRAIL_KEEP_MS
        store.addPoint(TrailPoint(now, 47.6, 19.1))
        assertEquals(1, store.state().trail.size)
        store.startTrail(500)
        assertEquals(now + AntiTheftStore.MAX_TRAIL_HOURS * AntiTheftStore.HOUR_MS, store.state().trailUntil)
        store.stopTrail()
        assertFalse(store.trailRunning())
        store.clearKept()
        assertTrue(store.state().trail.isEmpty())
    }

    @Test
    fun aSimChangeIsNoticedOnceAndTheFirstLookOnlyRemembers() = runTest {
        val store = AntiTheftStore(InMemoryKeyValueStore(), backgroundScope) { now }
        store.state()
        val home = simPrint(listOf("0:1:1911:23430"))
        assertFalse(store.simSeen(home))
        assertFalse(store.simSeen(home))
        assertTrue(store.simSeen(simPrint(listOf("0:7:2001:21670"))))
        assertEquals(1, store.state().events.count { it.kind == TheftEvent.Kind.SimChanged })
        // The print never holds the cards' own details.
        assertFalse("23430" in home)
        assertEquals("none", simPrint(emptyList()))
    }

    @Test
    fun theToolsArgumentsAreChecked() {
        assertEquals(TheftLocationAction.Now, parseTheftLocationAction(buildJsonObject { }))
        assertEquals(TheftLocationAction.TrailStart, parseTheftLocationAction(buildJsonObject { put("action", "trail_start") }))
        assertFailsWith<PhoneToolException> { parseTheftLocationAction(buildJsonObject { put("action", "teleport") }) }
        assertEquals(listOf(true, false), theftCameras(buildJsonObject { }))
        assertEquals(listOf(false), theftCameras(buildJsonObject { put("camera", "back") }))
        assertFailsWith<PhoneToolException> { theftCameras(buildJsonObject { put("camera", "side") }) }
        assertEquals(30, theftAudioSeconds(buildJsonObject { }, PhoneTools4Settings()))
        assertEquals(90, theftAudioSeconds(buildJsonObject { put("seconds", 600) }, PhoneTools4Settings()))
        assertEquals(24, theftTrailHours(buildJsonObject { }))
        assertEquals(AntiTheftStore.MAX_TRAIL_HOURS, theftTrailHours(buildJsonObject { put("hours", 1000) }))
    }

    @Test
    fun theCodeAndTheTrailSurviveARestart() = runTest {
        val kept = InMemoryKeyValueStore()
        val first = AntiTheftStore(kept, backgroundScope) { now }
        first.state()
        first.setCode("tulip-42")
        first.startTrail(5)
        withTimeout(10_000) { while (kept.get("phonetools4.theft.v1")?.contains("trailUntil") != true) yield() }
        assertFalse(kept.get("phonetools4.theft.v1")!!.contains("tulip"))
        val again = AntiTheftStore(kept, backgroundScope) { now }
        assertTrue(again.state().hasCode)
        assertTrue(again.trailRunning())
        assertNull(antiTheftRefusal(PhoneTools4Settings(theftArmed = true), again, code("tulip-42")))
    }
}
