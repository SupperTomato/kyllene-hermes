package dev.hermeskotlin.core.files4

import dev.hermeskotlin.core.chat.DocumentOrigin
import dev.hermeskotlin.core.chat.SessionDocument
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.core.sessions.SessionMessage
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatFiles4HistoryTest {

    /** A stored transcript of [turns] turns, each a prompt and a reply delivering `/out/f<n>.txt`, oldest first. */
    private fun transcript(turns: Int): List<SessionMessage> = (1..turns).flatMap { n ->
        listOf(
            SessionMessage(id = n * 2L - 1, role = "user", content = JsonPrimitive("make file $n")),
            SessionMessage(id = n * 2L, role = "assistant", content = JsonPrimitive("Here: MEDIA:/out/f$n.txt")),
        )
    }

    /** Reads like the gateway: [limit] rows ending [offset] rows before the newest. */
    private fun reader(rows: List<SessionMessage>, reads: MutableList<Pair<Int, Int>>): suspend (Int, Int) -> List<SessionMessage>? = { offset, limit ->
        reads += offset to limit
        val end = (rows.size - offset).coerceAtLeast(0)
        rows.subList((end - limit).coerceAtLeast(0), end)
    }

    @Test
    fun pagesBackNewestFirstAndStopsWhenEnoughTurnedUp() = runTest {
        val reads = mutableListOf<Pair<Int, Int>>()
        val history = ChatFiles4History(cwd = null, pageSize = 4, pagesPerTap = 10, readPage = reader(transcript(10), reads))
        val first = history.loadMore(wanted = 3)
        assertEquals(listOf("f10.txt", "f9.txt", "f8.txt", "f7.txt"), first.documents.map { it.name })
        assertTrue(first.hasOlder)
        assertEquals(listOf(0 to 4, 4 to 4), reads)
        val all = history.loadMore(wanted = 100)
        assertEquals((10 downTo 1).map { "f$it.txt" }, all.documents.map { it.name })
        assertFalse(all.hasOlder)
        // Nothing more is read once the start of the chat was reached.
        val before = reads.size
        history.loadMore()
        assertEquals(before, reads.size)
    }

    @Test
    fun filesAlreadyOnScreenDontCountAsNew() = runTest {
        val reads = mutableListOf<Pair<Int, Int>>()
        val history = ChatFiles4History(cwd = null, pageSize = 4, pagesPerTap = 2, readPage = reader(transcript(10), reads))
        val known = setOf("/out/f10.txt", "/out/f9.txt", "/out/f8.txt", "/out/f7.txt")
        history.loadMore(known, wanted = 1)
        // The first page held only known files, so it read on to a second.
        assertEquals(2, reads.size)
    }

    @Test
    fun aFailedReadIsReportedAndKeepsWhatWasFound() = runTest {
        var calls = 0
        val history = ChatFiles4History(cwd = null, pageSize = 4) { _, _ ->
            if (calls++ == 0) transcript(2) else error("offline")
        }
        val first = history.loadMore(wanted = 1)
        assertEquals(2, first.documents.size)
        assertFalse(first.failed)
        assertTrue(first.hasOlder)
        val second = history.loadMore(wanted = 100)
        assertTrue(second.failed)
        assertEquals(2, second.documents.size)
    }

    @Test
    fun mergeKeepsTheLiveOrderAndAddsOnlyNewOnes() {
        fun doc(path: String) = SessionDocument(path.substringAfterLast('/'), DocumentOrigin.Produced, false, GatewayFile(path))
        val merged = chatFiles4Merge(listOf(doc("/a"), doc("/b")), listOf(doc("/b"), doc("/c")))
        assertEquals(listOf("/a", "/b", "/c"), merged.map { it.file?.path })
        assertEquals("Sent:x.png", chatFiles4Key(SessionDocument("x.png", DocumentOrigin.Sent, true, null)))
    }
}
