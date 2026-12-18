package dev.hermeskotlin.core.voice

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpokenDigestTest {
    @Test
    fun theInputCarriesTheRequestActivityWhatWasSaidAndTheText() {
        val input = buildNarrationInput(
            NarrationInput(
                NarrationKind.Progress,
                request = "  Compare   the two flight prices ",
                text = "Found two fares on fixture.example",
                tools = listOf("web_search: fares to Lisbon", ""),
                earlier = listOf("I’m looking up fares now."),
            ),
        )
        assertTrue(input.startsWith("User request: Compare the two flight prices"), input)
        assertTrue("Recent activity:\n- web_search: fares to Lisbon" in input, input)
        assertTrue("Already spoken (do NOT repeat):\n- I’m looking up fares now." in input, input)
        assertTrue(input.endsWith("Current thinking and findings:\nFound two fares on fixture.example"), input)
    }

    @Test
    fun aLongReplyIsSentAsItsHeadAndTail() {
        val reply = "a".repeat(3_000) + "MIDDLE" + "b".repeat(4_000)
        val input = buildNarrationInput(NarrationInput(NarrationKind.Final, text = reply))
        assertFalse("MIDDLE" in input)
        assertTrue(" … " in input)
        assertTrue(input.length < 5_600)
    }

    @Test
    fun narrationIsCleanedForTheVoice() {
        assertEquals("The build passed, all 12 tests green.", cleanNarration("  \"The **build** passed,\n all 12 tests `green`.\" "))
    }

    @Test
    fun onlyLongOrUnreadableRepliesAreDigested() {
        assertFalse(digestWorthy("Done, the lights are off."))
        assertTrue(digestWorthy("word ".repeat(80)))
        assertTrue(digestWorthy("Here:\n```\nls -la\n```"))
        assertTrue(digestWorthy("| a | b |\n|---|---|\n| 1 | 2 |"))
        assertTrue(digestWorthy("- one\n- two\n- three\n- four"))
    }

    @Test
    fun aDigestAsksTheAuxiliaryModelWithoutASession() = runTest {
        var asked: JsonObject? = null
        val narrator = SpokenNarrator { method, params, _ ->
            assertEquals("llm.oneshot", method)
            asked = params
            buildJsonObject { put("text", "\"I checked both fares: the morning one is 40 euros cheaper.\"") }
        }
        val said = narrator.narrate(NarrationInput(NarrationKind.Final, "Which fare?", "A long reply"), profile = "work")
        assertEquals("I checked both fares: the morning one is 40 euros cheaper.", said)
        val params = asked!!
        assertEquals(420, params["max_tokens"]!!.jsonPrimitive.int)
        assertEquals(JsonPrimitive("work"), params["profile"])
        assertEquals(JsonPrimitive(SpokenNarrator.TASK), params["task"])
        assertFalse("session_id" in params)
        assertTrue(params["instructions"]!!.jsonPrimitive.content.contains("NEVER punt to the screen"))
    }

    @Test
    fun progressAndAlertsAskForLess() = runTest {
        val tokens = mutableListOf<Int>()
        val narrator = SpokenNarrator { _, params, _ ->
            tokens += params["max_tokens"]!!.jsonPrimitive.int
            buildJsonObject { put("text", "Still comparing fares.") }
        }
        narrator.narrate(NarrationInput(NarrationKind.Progress, text = "thinking"), null)
        narrator.narrate(NarrationInput(NarrationKind.Prompt, text = "Delete the old backups?"), null)
        assertEquals(listOf(180, 180), tokens)
    }

    @Test
    fun aSlowFailedOrEmptyModelMeansTheUsualWords() = runTest {
        val slow = SpokenNarrator { _, _, _ -> awaitCancellation() }
        assertNull(slow.narrate(NarrationInput(NarrationKind.Final, text = "reply"), null))
        val broken = SpokenNarrator { _, _, _ -> error("no provider") }
        assertNull(broken.narrate(NarrationInput(NarrationKind.Final, text = "reply"), null))
        val empty = SpokenNarrator { _, _, _ -> buildJsonObject { put("text", " `` ") } }
        assertNull(empty.narrate(NarrationInput(NarrationKind.Final, text = "reply"), null))
        val disconnected = SpokenNarrator { _, _, _ -> null }
        assertNull(disconnected.narrate(NarrationInput(NarrationKind.Final, text = "reply"), null))
        // Nothing to narrate from asks nothing.
        var calls = 0
        assertNull(SpokenNarrator { _, _, _ -> calls++; null }.narrate(NarrationInput(NarrationKind.Final), null))
        assertEquals(0, calls)
    }
}
