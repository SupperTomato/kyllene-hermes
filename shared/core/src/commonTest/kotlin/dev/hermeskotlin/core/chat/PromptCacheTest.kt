package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.GatewayEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The prompt cache's live/cold deadline (`prompt_cache_warm_until`, hermes-agent after v0.23.5), read as Hermes's `mergeUsage` reads it. */
class PromptCacheTest {

    private fun event(type: String, payload: String) = GatewayEvent(type, Json.parseToJsonElement(payload).jsonObject, "stored-1", null)

    @Test
    fun aSessionUsageFrameCarriesTheDeadline() {
        val state = ChatState().reduce(event("session.usage", """{"prompt_cache_warm_until":1700000300.5}"""))

        assertEquals(1700000300.5, state.promptCacheWarmUntil)
    }

    @Test
    fun theUsageViewsKeyIsReadTooAndTheTopLevelOneWins() {
        val fromUsage = ChatState().reduce(event("session.usage", """{"usage":{"calls":3,"cache_warm_until":100.0}}"""))
        val both = ChatState().reduce(event("session.usage", """{"prompt_cache_warm_until":200.0,"usage":{"calls":3,"cache_warm_until":100.0}}"""))

        assertEquals(100.0, fromUsage.promptCacheWarmUntil)
        assertEquals(200.0, both.promptCacheWarmUntil)
    }

    @Test
    fun aBareColdFrameTurnsItColdAndANegativeOneCountsAsZero() {
        val warm = ChatState(promptCacheWarmUntil = 500.0)

        assertEquals(0.0, warm.reduce(event("session.usage", """{"prompt_cache_warm_until":0.0}""")).promptCacheWarmUntil)
        assertEquals(0.0, warm.reduce(event("session.usage", """{"prompt_cache_warm_until":-4}""")).promptCacheWarmUntil)
    }

    @Test
    fun aCompleteUsageViewWithoutItMeansUnknownAndAPartialOneChangesNothing() {
        val warm = ChatState(promptCacheWarmUntil = 500.0)

        assertNull(warm.reduce(event("message.complete", """{"text":"","usage":{"calls":4,"input":10}}""")).promptCacheWarmUntil)
        assertEquals(500.0, warm.reduce(event("session.usage", """{"usage":{"context_used":10}}""")).promptCacheWarmUntil)
        assertEquals(500.0, warm.reduce(event("message.delta", """{"text":"hi"}""")).promptCacheWarmUntil)
    }

    @Test
    fun aSessionInfosUsageSetsIt() {
        val state = ChatState().reduce(event("session.info", """{"model":"m","usage":{"calls":1,"cache_warm_until":321.0}}"""))

        assertEquals(321.0, state.promptCacheWarmUntil)
    }

    @Test
    fun theStatusIsJudgedOnThisDevicesClock() {
        assertNull(PromptCacheStatus.at(null, 1000.0))
        assertEquals(PromptCacheStatus.Cold, PromptCacheStatus.at(1000.0, 1000.0))
        assertEquals(PromptCacheStatus.Cold, PromptCacheStatus.at(0.0, 1000.0))
        assertEquals(PromptCacheStatus.Live(4, 1270.0), PromptCacheStatus.at(1270.0, 1000.0))
        assertEquals(PromptCacheStatus.Live(0, 1030.0), PromptCacheStatus.at(1030.0, 1000.0))
    }
}
