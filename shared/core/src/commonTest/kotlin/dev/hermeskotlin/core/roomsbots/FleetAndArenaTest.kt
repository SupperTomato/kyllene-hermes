package dev.hermeskotlin.core.roomsbots

import dev.hermeskotlin.core.chats3.ProfiledChat
import dev.hermeskotlin.core.sessions.SessionSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FleetAndArenaTest {

    private val now = 100_000.0

    private fun chat(id: String, profile: String = "ada", agoSeconds: Double) =
        ProfiledChat(profile, SessionSummary(id, lastActive = now - agoSeconds))

    @Test
    fun theBoardPutsWhatNeedsYouFirstThenWorkThenFinishedThenAFewIdle() {
        val chats = listOf(
            chat("idle-old", agoSeconds = 10_000.0),
            chat("done", agoSeconds = 600.0),
            chat("work", agoSeconds = 5_000.0),
            chat("ask", profile = "bob", agoSeconds = 9_000.0),
            chat("sub", agoSeconds = 8_000.0),
        )
        val live = mapOf(
            "work" to FleetLive(running = true),
            "ask" to FleetLive(waitingOn = "Needs approval"),
            "sub" to FleetLive(subagents = 2),
        )
        val board = fleetBoard(chats, live, now, idleShown = 1)
        assertEquals(listOf("ask", "work", "sub", "done", "idle-old"), board.map { it.chat.session.id })
        assertEquals(FleetState.NeedsYou, board[0].state)
        assertEquals("Needs approval", board[0].waitingOn)
        assertEquals(2, board[2].subagents)
        // Ten minutes of thirty: a third faded.
        assertTrue(board[3].fade in 0.6f..0.7f, board[3].fade.toString())
        assertEquals(1, fleetBoard(chats, live, now, idleShown = 0).count { it.state == FleetState.Completed })
        assertEquals(mapOf(FleetState.NeedsYou to 1, FleetState.Running to 2, FleetState.Completed to 1, FleetState.Idle to 1), fleetCounts(board))
    }

    @Test
    fun theArenaSaysItsPaidTurnsAndNeedsATopicAndTwoBots() {
        assertEquals(3, arenaTurns(ArenaMode.Single, 3))
        assertEquals(6, arenaTurns(ArenaMode.Battle, 3))
        assertEquals(4, arenaTurns(ArenaMode.Brainstorm, 3))
        assertTrue(arenaReady("Which framework?", 2))
        assertFalse(arenaReady(" ", 3))
        assertFalse(arenaReady("x", 1))
        assertFalse(arenaReady("x", ARENA_MAX_BOTS + 1))
    }

    @Test
    fun roundTwoShowsEachBotTheOthersGoodAnswersOnly() {
        val answers = listOf(
            ArenaAnswer("ada", 1, "Use A"),
            ArenaAnswer("bob", 1, "Use B"),
            ArenaAnswer("cy", 1, "", error = "timeout"),
        )
        assertEquals(listOf("bob" to "Use B"), arenaOthers(answers, "ada"))
        val prompt = ArenaPrompts.battle("Pick one", "Use A", arenaOthers(answers, "ada"))
        assertTrue("Your earlier answer:\nUse A" in prompt && "### bob\nUse B" in prompt && "cy" !in prompt)
        val synthesis = ArenaPrompts.synthesis("Trip", listOf("ada" to "Beach", "bob" to "Hike"))
        assertTrue("exactly 5" in synthesis && "### ada\nBeach" in synthesis)
    }
}
