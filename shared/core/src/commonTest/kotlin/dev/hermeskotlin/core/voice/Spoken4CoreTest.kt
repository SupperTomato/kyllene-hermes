package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.Spoken4PrefixRule
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class Spoken4CoreTest {
    @Test
    fun queueResumesAtNextCompleteParagraph() = runTest {
        val storage = InMemoryKeyValueStore()
        val queue = Spoken4Queue(storage)
        val words = spoken4Paragraphs("First line\n\n```sh\nprivate_code\n```\n\n**Second line**\n\nThird line")
        assertEquals(listOf("First line", "Second line", "Third line"), words)
        val entry = Spoken4QueueEntry("https://fixture.example", "home", "reply", words)
        assertTrue(queue.add(entry))
        assertTrue(queue.add(entry))
        val next = assertNotNull(queue.complete(entry))
        assertEquals(1, next.next)
        assertNull(queue.complete(entry))
        val restarted = Spoken4Queue(storage)
        restarted.load()
        assertEquals(listOf(next), restarted.entries.value)
        val last = assertNotNull(restarted.complete(next))
        assertEquals(2, last.next)
        assertNull(restarted.complete(last))
        assertTrue(restarted.entries.value.isEmpty())
    }

    @Test
    fun prefixesMatchAtTheStartAndRespectWordBoundaries() {
        val quick = Spoken4PrefixRule("Quick", "Briefly:", "fast-model", "fixture")
        val home = Spoken4PrefixRule("Home", bot = "home")
        assertNull(spoken4Route("quickly find out", listOf(quick)))
        assertNull(spoken4Route("Go home, please", listOf(home)))
        assertEquals(Spoken4Routed(quick, "Briefly: tell me the time"), spoken4Route("QUICK, tell me the time", listOf(quick)))
        assertEquals(Spoken4Routed(home, "turn off the lights"), spoken4Route("Home: turn off the lights", listOf(home)))
    }

    @Test
    fun speechExtendsHoldOnlyUpToTheCap() {
        assertFalse(StopHold().holding(0))
        val hold = StopHold().stopped(50)
        val end = 50 + StopHold.HOLD_MS
        assertTrue(hold.holding(end - 1))
        assertFalse(hold.holding(end))
        val speaking = hold.talking(end - 1)
        assertTrue(speaking.holding(end + 1))
        val extended = speaking.doneTalking(end + 400)
        assertTrue(extended.holding(end + 401))
        assertFalse(extended.talking(end).doneTalking(50 + StopHold.CAP_MS).holding(50 + StopHold.CAP_MS))
        assertFalse(speaking.holding(50 + StopHold.CAP_MS))
    }

    @Test
    fun sideEffectsMatchAtTheStartOfClausesInThreeLanguages() {
        assertEquals("send", GoAheadCheck.effect("Could you send that file?"))
        assertEquals("delete", GoAheadCheck.effect("Read the note, then delete the old file."))
        assertEquals("réserve", GoAheadCheck.effect("S’il te plaît, réserve une table."))
        assertEquals("compra", GoAheadCheck.effect("¿Podrías compra entradas?"))
        assertEquals("turn off", GoAheadCheck.effect("Turn off the lights."))
        assertNull(GoAheadCheck.effect("Tell me how to send that file."))
        assertNull(GoAheadCheck.effect("Remind me about the appointment."))
        val spoken = "Home, send the bill to me"
        val routed = spoken4Route(spoken, listOf(Spoken4PrefixRule("Home", "As my assistant")))
        assertTrue(GoAheadCheck.needsConfirmation(spoken, routed))
    }

    @Test
    fun liveFlagIsOptionalAndMustBeBoolean() {
        val raw = """{"type":"session.delegation.created","delegation":{"id":"request","requires_approval":true}}"""
        assertEquals(LiveEvent.Delegation("request", true), parseLiveEvent(raw))
        assertEquals(LiveEvent.Delegation("request"), parseLiveEvent(raw.replace("true", "\"true\"")))
    }
}
