package dev.hermeskotlin.ui.inbox

import dev.hermeskotlin.core.inbox.InboxRun
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Push4InboxBotsTest {

    private fun run(bot: String, job: String, at: Long) =
        InboxRun(bot = bot, job = job, run = "2026-10-12_00-00-${(at % 60).toString().padStart(2, '0')}", at = at, text = "Report $at")

    private val runs = listOf(run("work", "digest", 30), run("default", "brief", 20), run("work", "brief", 10))

    @Test
    fun aPillPerBotTheOneThatReportedLastFirstWithItsUnread() {
        val chips = push4BotChips(runs) { it.at > 15 }
        assertEquals(listOf("work", "default"), chips.map { it.bot })
        assertEquals(listOf(1, 1), chips.map { it.unread })
        assertEquals(listOf(2, 1), chips.map { it.runs })
    }

    @Test
    fun narrowingToABotNarrowsTheFoldersChipsCountsAndList() {
        val state = InboxUiState(runs = runs, botFilter = "work")
        assertTrue(state.manyBots)
        assertEquals("work", state.shownBot)
        assertEquals(listOf("digest", "brief"), state.shown.map { it.job })
        assertEquals(setOf("work"), state.folders.map { it.newest.bot }.toSet())
        assertEquals(2, state.unread)
        val all = state.copy(botFilter = null)
        assertEquals(3, all.shown.size)
    }

    @Test
    fun aBotWithNoReportsLeftShowsEveryBotAgainAndOneBotShowsNoPills() {
        val gone = InboxUiState(runs = runs, botFilter = "retired")
        assertNull(gone.shownBot)
        assertEquals(3, gone.shown.size)
        assertFalse(InboxUiState(runs = runs.filter { it.bot == "work" }).manyBots)
        assertEquals("@work", push4BotLabel("work"))
    }
}
