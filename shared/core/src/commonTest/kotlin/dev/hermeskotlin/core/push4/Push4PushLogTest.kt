package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Push4PushLogTest {

    private fun entry(id: String, at: Long, text: String = "Report $id") = Push4LogEntry(id = id, at = at, source = "anywhere", kind = "bot_message", bot = "work", text = text)

    @Test
    fun theLogKeepsTheNewestWithinItsCapsAndClearsWithTheInbox() = runTest {
        var now = 10_000_000L
        val store = InMemoryKeyValueStore()
        val log = Push4PushLog(store) { now }
        repeat(Push4PushLog.MAX_ENTRIES + 5) { log.add(entry("e$it", now - 1_000 + it)) }
        assertEquals(Push4PushLog.MAX_ENTRIES, log.entries.value.size)
        assertEquals("e${Push4PushLog.MAX_ENTRIES + 4}", log.entries.value.first().id)
        log.add(entry("long", now, "x".repeat(Push4PushLog.MAX_TEXT + 50)))
        assertEquals(Push4PushLog.MAX_TEXT, log.entries.value.first().text.length)

        // Read again from the store, a month on: what is older than 30 days is gone.
        now += Push4PushLog.MAX_AGE_SECONDS + 1
        val reread = Push4PushLog(store) { now }
        reread.load()
        assertTrue(reread.entries.value.isEmpty())

        log.clear()
        assertTrue(log.entries.value.isEmpty())
        assertNull(store.get(Push4PushLog.KEY))
    }

    @Test
    fun forgettingAGatewayDropsOnlyItsPushes() = runTest {
        val log = Push4PushLog(InMemoryKeyValueStore()) { 1_000L }
        log.add(entry("a", 900).copy(gateway = "https://one.fixture.example"))
        log.add(entry("b", 950).copy(gateway = "https://two.fixture.example"))
        log.forget("https://one.fixture.example")
        assertEquals(listOf("b"), log.entries.value.map { it.id })
    }

    @Test
    fun proposalMarkersAreReadOnceEachAndAnsweredAsTheCommandSays() {
        assertEquals(listOf(12, 3), push4Proposals("Plan [proposal:12] or [proposal:3], see [proposal:12]"))
        assertEquals(emptyList(), push4Proposals("no markers [proposal:] [proposal:x]"))
        assertEquals("/proposal yes 12", push4ProposalCommand(12, approve = true))
        assertEquals("/proposal no 3", push4ProposalCommand(3, approve = false))
    }
}
