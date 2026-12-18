package dev.hermeskotlin.ui.chatnav4

import dev.hermeskotlin.core.chat.Waiting
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.ui.sessions.RowStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class ChatNav4CatchUpTest {
    private fun chat(id: String, at: Double, archived: Boolean = false) = SessionSummary(id, title = "Chat $id", lastActive = at, archived = archived)

    private val rows = listOf(chat("a", 10.0), chat("b", 30.0), chat("c", 20.0), chat("d", 40.0), chat("x", 50.0, archived = true))
    private val statuses = mapOf(
        "a" to RowStatus(unread = true),
        "b" to RowStatus(unread = true),
        "c" to RowStatus(waiting = Waiting.Question),
        // Running: its reply isn't one to catch up on yet.
        "d" to RowStatus(unread = true, running = true),
        "x" to RowStatus(unread = true),
    )

    @Test
    fun dealsWaitingChatsFirstThenUnreadNewestFirst() {
        val deck = CatchUpDeck.deal(rows, statuses)
        assertEquals(listOf("c", "b", "a"), deck.cards.map { it.id })
        assertEquals("c", deck.top?.id)
        assertEquals(3, deck.left)
    }

    @Test
    fun eachVerdictMovesToTheNextCardUntilNoneAreLeft() {
        var deck = CatchUpDeck.deal(rows, statuses)
        deck = deck.decide(CatchUpVerdict.Read)
        assertEquals("b", deck.top?.id)
        deck = deck.decide(CatchUpVerdict.Kept).decide(CatchUpVerdict.Read)
        assertNull(deck.top)
        assertEquals(0, deck.left)
        // Nothing left to decide: nothing changes.
        assertSame(deck, deck.decide(CatchUpVerdict.Read))
    }

    @Test
    fun undoBringsTheLastCardBackWithWhatWasDone() {
        val deck = CatchUpDeck.deal(rows, statuses).decide(CatchUpVerdict.Read).decide(CatchUpVerdict.Kept)
        val (back, last) = deck.undo()
        assertEquals("b", back.top?.id)
        assertEquals("b" to CatchUpVerdict.Kept, last?.let { it.first.id to it.second })
        val (first, read) = back.undo()
        assertEquals("c", first.top?.id)
        assertEquals(CatchUpVerdict.Read, read?.second)
        assertNull(first.undo().second)
    }

    @Test
    fun nothingToCatchUpOnIsAnEmptyDeck() {
        assertEquals(0, CatchUpDeck.deal(rows, emptyMap()).left)
    }
}
