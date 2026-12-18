package dev.hermeskotlin.core.voice.handsfree

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** handsfree4's addressing rules, aside gate and quick check, all with invented lines. */
class Handsfree4AsidesTest {
    private val names = handsfree4Names("kitchen")

    @Test
    fun aLineCallingHermesByNameIsAddressed() {
        for (line in listOf(
            "Hermes, what's on my calendar today?",
            "okay Hermes remind me to call the plumber",
            "Hey Hermes the lights are off",
            "what's the weather tomorrow, Hermes?",
            "can you, Hermes, check the train times",
            "Hermes.",
            "Luna, set a timer for ten minutes",
            "kitchen, what's for dinner",
        )) assertTrue(Handsfree4Addressing.addressed(line, names), line)
    }

    @Test
    fun aNameOnlyMentionedIsNotAddressed() {
        for (line in listOf(
            "Hermes said it would rain",
            "tell Hermes's owner I'm late",
            "my friend, Hermes, is coming over",
            "He said, \"Hermes, what's on today?\"",
            "could you pass the salt",
            "I think the meeting moved to three",
        )) assertFalse(Handsfree4Addressing.addressed(line, names), line)
    }

    @Test
    fun aBareNameOrAFixedClaimClaimsButARequestDoesNot() {
        for (line in listOf("Hermes", "Hermes.", "um, Hermes please", "Hermes, that was for you", "that was for Hermes", "Hermes go ahead")) {
            assertTrue(Handsfree4Addressing.bareName(line, names), line)
        }
        for (line in listOf("Hermes, go ahead and delete it", "is it Hermes", "okay Hermes", "")) {
            assertFalse(Handsfree4Addressing.bareName(line, names), line)
        }
    }

    @Test
    fun theDefaultProfileAddsNoName() {
        assertEquals(listOf("Hermes", "Luna"), handsfree4Names("default"))
        assertEquals(listOf("Hermes", "Luna"), handsfree4Names(null))
        assertEquals(listOf("Hermes", "Luna", "kitchen"), handsfree4Names(" kitchen "))
    }

    @Test
    fun theGateIsOpenAtTheStartAndClosesAfterQuiet() {
        val gate = Handsfree4AsideGate(quietMs = 30_000)
        gate.started(0)
        assertEquals(Handsfree4Admission.Send("what time is it"), gate.decide("what time is it", names, null, 5_000))
        // A reply ended at 20 s: the quiet counts from there.
        gate.activity(20_000)
        assertIs<Handsfree4Admission.Send>(gate.decide("and tomorrow", names, null, 45_000))
        // 40 s with nothing to Hermes: a line without the name is held.
        assertEquals(Handsfree4Admission.Held(Handsfree4HeldWhy.Quiet), gate.decide("honey, did you feed the cat", names, null, 85_001))
        assertFalse(gate.open)
        // The name opens it again.
        assertEquals(Handsfree4Admission.Send("Hermes, add cat food to the list"), gate.decide("Hermes, add cat food to the list", names, null, 90_000))
        assertTrue(gate.open)
    }

    @Test
    fun aHeldLineIsSentWhenItsNameFollowsInTime() {
        val gate = Handsfree4AsideGate(quietMs = 30_000)
        gate.started(0)
        assertIs<Handsfree4Admission.Held>(gate.decide("turn off the oven", names, null, 40_000))
        assertTrue(gate.holding(45_000))
        assertEquals(Handsfree4Admission.Send("turn off the oven", claimed = true), gate.decide("Hermes, that was for you", names, null, 45_000))
        assertFalse(gate.holding(45_001))
    }

    @Test
    fun aClaimTooLateSendsOnlyTheName() {
        val gate = Handsfree4AsideGate(quietMs = 30_000)
        gate.started(0)
        assertIs<Handsfree4Admission.Held>(gate.decide("turn off the oven", names, null, 40_000))
        assertEquals(Handsfree4Admission.Send("Hermes"), gate.decide("Hermes", names, null, 50_001))
    }

    @Test
    fun aNewLineReplacesTheHeldOne() {
        val gate = Handsfree4AsideGate(quietMs = 30_000)
        gate.started(0)
        gate.decide("first aside", names, null, 40_000)
        gate.decide("second aside", names, null, 42_000)
        assertEquals(Handsfree4Admission.Send("second aside", claimed = true), gate.decide("Hermes", names, null, 43_000))
    }

    @Test
    fun theQuickCheckDecidesLinesWithoutTheName() {
        val gate = Handsfree4AsideGate(quietMs = 30_000)
        gate.started(0)
        // Heard as for the room while open: held, and the gate closes.
        assertEquals(Handsfree4Admission.Held(Handsfree4HeldWhy.Room), gate.decide("can you grab the door", names, Handsfree4Verdict.Room, 1_000))
        assertFalse(gate.open)
        // Heard as for Hermes while closed: it goes, and opens the gate.
        assertIs<Handsfree4Admission.Send>(gate.decide("what's the forecast", names, Handsfree4Verdict.ForHermes, 2_000))
        assertTrue(gate.open)
        // A name beats the check.
        assertIs<Handsfree4Admission.Send>(gate.decide("Hermes, what's next", names, Handsfree4Verdict.Room, 3_000))
    }

    @Test
    fun theJudgeAsksTheSmallModelOneWord() = runTest {
        var params: JsonObject? = null
        val judge = Handsfree4AsideJudge { method, p, _ ->
            assertEquals("llm.oneshot", method)
            params = p
            buildJsonObject { put("text", "ROOM") }
        }
        assertEquals(Handsfree4Verdict.Room, judge.judge("pass me the keys", "Your train leaves at 6.", "kitchen"))
        val sent = params!!
        assertEquals(JsonPrimitive(Handsfree4AsideJudge.TASK), sent["task"])
        assertEquals(JsonPrimitive("kitchen"), sent["profile"])
        assertTrue(sent["input"].toString().contains("LINE: pass me the keys"))
        assertTrue(sent["input"].toString().contains("Your train leaves at 6."))
    }

    @Test
    fun anUnclearSlowOrFailedJudgeLeavesItToThePhone() = runTest {
        assertNull(Handsfree4AsideJudge { _, _, _ -> buildJsonObject { put("text", "maybe") } }.judge("x", null, null))
        assertNull(Handsfree4AsideJudge { _, _, _ -> error("offline") }.judge("x", null, null))
        assertNull(Handsfree4AsideJudge { _, _, _ -> null }.judge("x", null, null))
        assertNull(Handsfree4AsideJudge { _, _, _ -> delay(60_000); buildJsonObject { put("text", "ROOM") } }.judge("x", null, null))
        assertNull(Handsfree4AsideJudge { _, _, _ -> error("never asked") }.judge("  ", null, null))
    }

    @Test
    fun verdictsAreReadFromTheOneWord() {
        assertEquals(Handsfree4Verdict.ForHermes, Handsfree4AsideJudge.verdictOf("ASSISTANT"))
        assertEquals(Handsfree4Verdict.ForHermes, Handsfree4AsideJudge.verdictOf(" assistant."))
        assertEquals(Handsfree4Verdict.Room, Handsfree4AsideJudge.verdictOf("Room"))
        assertNull(Handsfree4AsideJudge.verdictOf("ASSISTANT or ROOM"))
        assertNull(Handsfree4AsideJudge.verdictOf(""))
    }

    @Test
    fun aCallLineTooShortToTellGoesButAnotherVoiceDoesNot() {
        assertTrue(VoiceMatchDecision(VoiceMatchVerdict.TooShort).passesFor(VoiceMatchUse.Line))
        assertFalse(VoiceMatchDecision(VoiceMatchVerdict.TooShort).passesFor(VoiceMatchUse.Wake))
        assertFalse(VoiceMatchDecision(VoiceMatchVerdict.DifferentSpeaker, 0.1f).passesFor(VoiceMatchUse.Line))
        assertTrue(VoiceMatchDecision(VoiceMatchVerdict.Accepted, 0.8f).passesFor(VoiceMatchUse.Line))
        assertTrue(VoiceMatchDecision(VoiceMatchVerdict.NotEnrolled).passesFor(VoiceMatchUse.Line))
    }
}
