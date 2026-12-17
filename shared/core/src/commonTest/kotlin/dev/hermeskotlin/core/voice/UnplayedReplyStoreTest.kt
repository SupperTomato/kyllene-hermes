package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UnplayedReplyStoreTest {
    private fun reply(key: String, at: Long, session: String = "s1", text: String = "Reply $key") =
        UnplayedReply(key, "https://gw", null, session, text, at)

    @Test
    fun aKeptReplySurvivesANewStoreOnTheSameData() = runTest {
        val data = InMemoryKeyValueStore()
        var now = 1_000L
        UnplayedReplyStore(data, { now }).keep(reply("a", now))
        // The app was closed and opened again.
        val again = UnplayedReplyStore(data, { now })
        assertEquals(listOf("a"), again.refresh().map { it.key })
        assertEquals("a", again.latestFor("https://gw", "s1")?.key)
    }

    @Test
    fun aHeardReplyGoes() = runTest {
        var now = 1_000L
        val store = UnplayedReplyStore(InMemoryKeyValueStore(), { now })
        store.keep(reply("a", now))
        store.keep(reply("b", now))
        store.heard("a")
        assertEquals(listOf("b"), store.refresh().map { it.key })
    }

    @Test
    fun oldAndFutureDatedRepliesExpire() = runTest {
        var now = 10_000L
        val store = UnplayedReplyStore(InMemoryKeyValueStore(), { now }, ttlMs = 5_000)
        store.keep(reply("old", 4_000))
        store.keep(reply("future", 20_000))
        store.keep(reply("fresh", 9_000))
        assertEquals(listOf("fresh"), store.refresh().map { it.key })
        now = 15_000
        assertEquals(emptyList(), store.refresh())
    }

    @Test
    fun itKeepsOnlyTheNewestAndOneEntryPerReply() = runTest {
        val now = 1_000L
        val store = UnplayedReplyStore(InMemoryKeyValueStore(), { now }, maxEntries = 2)
        store.keep(reply("a", now))
        store.keep(reply("b", now))
        store.keep(reply("a", now, text = "again"))
        store.keep(reply("c", now))
        assertEquals(listOf("a", "c"), store.refresh().map { it.key })
        assertEquals("again", store.refresh().first().text)
    }

    @Test
    fun aBlankReplyIsntKeptAndAnotherSessionsIsntOffered() = runTest {
        val now = 1_000L
        val store = UnplayedReplyStore(InMemoryKeyValueStore(), { now })
        store.keep(reply("a", now, text = "  "))
        store.keep(reply("b", now, session = "s2"))
        assertNull(store.latestFor("https://gw", "s1"))
        assertNull(store.latestFor("https://other", "s2"))
        assertEquals("b", store.latestFor("https://gw", "s2")?.key)
    }
}
