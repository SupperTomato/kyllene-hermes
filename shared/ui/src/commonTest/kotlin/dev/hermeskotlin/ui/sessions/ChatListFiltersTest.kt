package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.core.sessions.CRON_SOURCE
import dev.hermeskotlin.core.sessions.SessionSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Upstream #741: the chat list's orders and filters. */
class ChatListFiltersTest {

    private val a = SessionSummary("a", title = "Chat 10", startedAt = 100.0, lastActive = 900.0, messageCount = 3)
    private val b = SessionSummary("b", title = "chat 2", startedAt = 300.0, lastActive = 500.0, messageCount = 12, pinned = true)
    private val c = SessionSummary("c", title = "Alpha", startedAt = 200.0, lastActive = null, messageCount = 7)

    @Test
    fun eachOrderSortsAsItSays() {
        val rows = listOf(a, b, c)
        assertEquals(listOf("b", "a", "c"), sortChats(rows, ChatSort.Recent, pinsFirst = true).map { it.id })
        assertEquals(listOf("a", "b", "c"), sortChats(rows, ChatSort.Recent, pinsFirst = false).map { it.id })
        // A chat's activity falls back to when it started (c: 200).
        assertEquals(listOf("c", "b", "a"), sortChats(rows, ChatSort.Oldest, pinsFirst = false).map { it.id })
        // A chat with no activity at all goes last, whichever way.
        val none = SessionSummary("n", title = "Never")
        assertEquals("n", sortChats(rows + none, ChatSort.Oldest, pinsFirst = false).last().id)
        assertEquals("n", sortChats(rows + none, ChatSort.Recent, pinsFirst = false).last().id)
        assertEquals(listOf("b", "c", "a"), sortChats(rows, ChatSort.Created, pinsFirst = false).map { it.id })
        assertEquals(listOf("c", "b", "a"), sortChats(rows, ChatSort.Title, pinsFirst = false).map { it.id })
        assertEquals(listOf("b", "c", "a"), sortChats(rows, ChatSort.Messages, pinsFirst = false).map { it.id })
        // Pinned first keeps the order among the pinned and the rest.
        assertEquals(listOf("b", "c", "a"), sortChats(rows, ChatSort.Title, pinsFirst = true).map { it.id })
    }

    @Test
    fun titlesCompareAsAPersonReadsThem() {
        assertTrue(naturalCompare("Chat 2", "Chat 10") < 0)
        assertTrue(naturalCompare("chat 2", "Chat 2") == 0)
        assertTrue(naturalCompare("Chat 007", "Chat 8") < 0)
        assertTrue(naturalCompare("Ab", "Abc") < 0)
    }

    @Test
    fun theScopeNarrowsByModelAndScheduledRuns() {
        val run = SessionSummary("r", title = "Nightly", source = CRON_SOURCE, model = "m1")
        val chat = SessionSummary("x", title = "Mine", source = "app", model = "m2")
        assertTrue(run.matchesList(ChatListScope()))
        assertFalse(run.matchesList(ChatListScope(hideScheduled = true)))
        assertTrue(chat.matchesList(ChatListScope(hideScheduled = true)))
        assertFalse(chat.matchesList(ChatListScope(model = "m1")))
        assertTrue(run.matchesList(ChatListScope(model = "m1")))
        assertFalse(ChatListScope().active)
        assertTrue(ChatListScope(model = "m1").active)
        assertEquals(listOf("m1", "m2", "m3"), chatListModels(listOf(run, chat, SessionSummary("y", model = " ")), "m3"))
    }

    @Test
    fun showKeepsTheChatsItNames() {
        val unread = RowStatus(unread = true)
        val running = RowStatus(running = true)
        assertTrue(AttentionFilter.Unread.keeps(a, unread, draft = false))
        assertFalse(AttentionFilter.Unread.keeps(a, running, draft = false))
        assertTrue(AttentionFilter.Pinned.keeps(b, null, draft = false))
        assertFalse(AttentionFilter.Pinned.keeps(a, null, draft = false))
        assertTrue(AttentionFilter.Drafts.keeps(a, null, draft = true))
        assertFalse(AttentionFilter.Drafts.keeps(a, null, draft = false))
        assertTrue(AttentionFilter.All.keeps(a, null, draft = false))
        assertTrue(AttentionFilter.Running.keeps(a, running, draft = false))
    }
}
