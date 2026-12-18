package dev.hermeskotlin.core.composer4

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The desk screen's glance: reading Hermes's answer defensively, and at most one ask per quarter hour. */
class DeskGlanceTest {

    @Test
    fun readsTheJsonInsideFencesAndWords() {
        val answer = "Here you go:\n```json\n{\"next_event\": {\"title\": \"Dentist\", \"start\": \"09:30\"}, \"unread_mail\": 4}\n```"
        assertEquals(DeskGlance("Dentist", "09:30", 4), parseDeskGlance(answer))
    }

    @Test
    fun acceptsLooseShapes() {
        assertEquals(DeskGlance("Standup", null, 12), parseDeskGlance("{\"next_event\": \"Standup\", \"unread_mail\": \"12 new\"}"))
        assertEquals(DeskGlance(null, null, 0), parseDeskGlance("{\"next_event\": null, \"unread_mail\": 0}"))
    }

    @Test
    fun nothingUsableIsNull() {
        assertNull(parseDeskGlance(null))
        assertNull(parseDeskGlance("I can't check your calendar."))
        assertNull(parseDeskGlance("{\"next_event\": null, \"unread_mail\": null}"))
        assertNull(parseDeskGlance("{not json at all}"))
        assertNull(parseDeskGlance("{\"unread_mail\": -3}"))
    }

    @Test
    fun theTitleIsTidiedAndCut() {
        val long = "A".repeat(200)
        val read = parseDeskGlance("{\"next_event\": {\"title\": \"  Team\\n  sync  \"}, \"unread_mail\": null}")
        assertEquals("Team sync", read?.eventTitle)
        assertEquals(80, parseDeskGlance("{\"next_event\": \"$long\"}")?.eventTitle?.length)
    }

    @Test
    fun asksAtMostOncePerQuarterHourFailedOrNot() = runTest {
        var clock = 1_000_000L
        val prompts = mutableListOf<String>()
        var answer: String? = null
        val cache = DeskGlanceCache(ask = { prompts += it; answer }, now = { clock })
        // The first ask fails: nothing read, and it waits the full gap all the same.
        val failed = cache.refresh()
        assertTrue(failed.failed)
        assertEquals(1, prompts.size)
        assertEquals(DESK_GLANCE_PROMPT, prompts.single())
        clock += DESK_GLANCE_EVERY_MS - 1
        answer = "{\"unread_mail\": 2}"
        cache.refresh()
        assertEquals(1, prompts.size)
        clock += 1
        val read = cache.refresh()
        assertEquals(2, prompts.size)
        assertEquals(2, read.glance?.unreadMail)
        assertFalse(read.failed)
        // A failed ask later keeps the glance read before.
        answer = "nope"
        clock += DESK_GLANCE_EVERY_MS
        assertEquals(2, cache.refresh().glance?.unreadMail)
        cache.forget()
        assertNull(cache.state.value.glance)
    }

    @Test
    fun thePromptOnlyLooks() {
        assertTrue("don't send, change, create or delete" in DESK_GLANCE_PROMPT)
        assertFalse(Composer4Settings().deskGlance)
        assertFalse(Composer4Settings().deskOnCharge)
    }
}
