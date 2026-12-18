package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Ops4IterationsTest {
    private fun config(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun theRunningTurnsStepsAreTheCallsSinceItStarted() {
        val idle = ChatState(usage = SessionUsage(calls = 40), turnStartUsage = SessionUsage(calls = 30))
        assertNull(Ops4Iterations.running(idle))
        val running = idle.copy(running = true)
        assertEquals(10L, Ops4Iterations.running(running))
        // The agent was rebuilt: its counter went back, which says nothing about this turn.
        assertNull(Ops4Iterations.running(running.copy(usage = SessionUsage(calls = 3))))
        assertNull(Ops4Iterations.running(running.copy(turnStartUsage = null)))
    }

    @Test
    fun theBudgetIsMaxTurnsAsHermesResolvesIt() {
        assertEquals(60, Ops4Iterations.budgetOf(config("""{"agent":{"max_turns":60}}""")))
        assertEquals(90, Ops4Iterations.budgetOf(config("""{"max_turns":"90"}""")))
        for (none in listOf("""{}""", """{"agent":{"max_turns":null}}""", """{"agent":{"max_turns":0}}""", """{"agent":{"max_turns":"unlimited"}}""",
            """{"agent":{"max_turns":-1}}""", """{"agent":{"max_turns":true}}""", """{"agent":{"max_turns":[1]}}""")) {
            assertNull(Ops4Iterations.budgetOf(config(none)), none)
        }
    }

    @Test
    fun statsCountRepliesAveragesAndTheOnesAtTheCap() {
        fun reply(calls: Long) = ChatMessage.Assistant("r$calls", usage = TurnUsage(1, 1, 0, calls))
        val stats = Ops4Iterations.stats(listOf(reply(4), ChatMessage.User("u", "hi"), reply(10), reply(60)), budget = 60)
        assertEquals(Ops4StepStats(turns = 3, last = 60, average = 74 / 3.0, most = 60, atCeiling = 1), stats)
        assertEquals(0, Ops4Iterations.stats(listOf(reply(60)), budget = null).atCeiling)
        assertEquals(0.5f, Ops4Iterations.fraction(30, 60))
        assertNull(Ops4Iterations.fraction(30, null))
    }
}
