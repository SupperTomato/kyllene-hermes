package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.pet.PetState
import dev.hermeskotlin.core.rpc.GatewayEvent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Appearance3PulseTest {

    private fun event(type: String, session: String? = "s1", status: String? = null) =
        GatewayEvent(type = type, payload = buildJsonObject { status?.let { put("status", it) } }, sessionId = session, seq = null)

    @Test
    fun aTurnStartsWorksAndEnds() {
        var pulse = Appearance3Pulse(connected = true)
        pulse = appearance3PulseAfter(pulse, event("message.start"), 10)
        assertTrue(pulse.busy)
        assertEquals(Appearance3PulseKind.Started, pulse.last)
        pulse = appearance3PulseAfter(pulse, event("tool.start"), 20)
        assertEquals(Appearance3PulseKind.Tool, pulse.last)
        assertEquals(PetState.Run, appearance3PetPose(pulse, 25))
        pulse = appearance3PulseAfter(pulse, event("approval.request"), 30)
        assertEquals(PetState.Waiting, appearance3PetPose(pulse, 35))
        pulse = appearance3PulseAfter(pulse, event("message.complete"), 40)
        assertFalse(pulse.busy)
        assertEquals(4L, pulse.count)
        assertEquals(PetState.Wave, appearance3PetPose(pulse, 41))
        assertEquals(PetState.Idle, appearance3PetPose(pulse, 41 + APPEARANCE3_FLASH_MS + 1))
    }

    @Test
    fun aFailedTurnSlumpsAndOtherEventsChangeNothing() {
        var pulse = appearance3PulseAfter(Appearance3Pulse(connected = true), event("message.start"), 1)
        val same = appearance3PulseAfter(pulse, event("message.delta"), 2)
        assertEquals(pulse, same)
        pulse = appearance3PulseAfter(pulse, event("message.complete", status = "error"), 3)
        assertEquals(Appearance3PulseKind.Failed, pulse.last)
        assertEquals(PetState.Failed, appearance3PetPose(pulse, 4))
    }

    @Test
    fun withoutAConnectionThePetRests() {
        assertEquals(PetState.Idle, appearance3PetPose(Appearance3Pulse(connected = false, running = setOf("s")), 0))
    }

    @Test
    fun ripplesSpreadFadeAndAreCapped() {
        val ripples = Appearance3Ripples(lifeMs = 1000, max = 3)
        repeat(5) { ripples.add(Appearance3PulseKind.Tool, now = it.toLong()) }
        assertEquals(3, ripples.ripples.size)
        val first = ripples.ripples.first()
        assertTrue(first.x in 0f..1f && first.y in 0f..1f)
        assertEquals(0.5f, ripples.progress(first, first.startedAt + 500))
        assertTrue(ripples.prune(1001))
        assertFalse(ripples.prune(5000))
        assertTrue(ripples.ripples.isEmpty())
    }

    @Test
    fun starsStayPut() {
        val a = appearance3Stars(20)
        val b = appearance3Stars(20)
        assertEquals(a.map { it.toList() }, b.map { it.toList() })
        assertTrue(a.all { it[0] in 0f..1f && it[1] in 0f..1f })
    }

    @Test
    fun theFontCatalogueIsPinned() {
        val ids = appearance3FontCatalogue.map { it.id }
        assertEquals(ids.toSet().size, ids.size)
        assertEquals(40, APPEARANCE3_FONTS_COMMIT.length)
        for (family in appearance3FontCatalogue) {
            assertTrue(family.files.isNotEmpty(), family.id)
            for (f in family.files) {
                assertTrue(f.file.sha256 && Regex("[0-9a-f]{64}").matches(f.file.hash), "${family.id} ${f.file.path}")
                assertTrue(f.file.bytes > 10_000, family.id)
                val url = family.url(f.file)
                assertTrue(url.startsWith("https://raw.githubusercontent.com/google/fonts/$APPEARANCE3_FONTS_COMMIT/ofl/"), url)
                assertFalse('[' in url || ']' in url || ',' in url, url)
            }
        }
        // Small enough to download on a phone without asking twice: the largest family is under 2 MB.
        assertTrue(appearance3FontCatalogue.maxOf { it.bytes } < 2_000_000)
        assertEquals(listOf("inter"), appearance3FontsMatching("INT", null).map { it.id })
        assertTrue(appearance3FontsMatching("", Appearance3FontCategory.Mono).all { it.category == Appearance3FontCategory.Mono })
    }
}
