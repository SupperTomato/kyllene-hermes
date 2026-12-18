package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.settings.Voice4Settings
import dev.hermeskotlin.core.voice.DeviceLock
import dev.hermeskotlin.core.voice.NarrationInput
import dev.hermeskotlin.core.voice.NarrationKind
import dev.hermeskotlin.core.voice.OutputPriming
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.SpokenNarrator
import dev.hermeskotlin.core.voice.VoiceNarrationLine
import dev.hermeskotlin.core.voice.VoiceProgressKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Voice4HooksTest {
    private class PrimingPlayer : SpeechPlayer, OutputPriming {
        var primed = 0
        var stopped = 0
        override suspend fun play(audio: SpokenAudio) = Unit
        override fun primeReply(): Boolean {
            primed++
            return true
        }
        override fun stopPriming() {
            stopped++
        }
    }

    private val long = "The deploy finished. " + "Every service came back healthy and the logs are clean. ".repeat(8)

    private fun chat(vararg messages: ChatMessage, running: Boolean = false) = ChatState(messages = messages.toList(), running = running)

    @Test
    fun theDefaultsChangeNothingButThePhantomFilterAndTheMicFallback() {
        val v = AppSettings().voice4
        assertTrue(v.dropWhisperPhantoms)
        assertTrue(!v.silentHeadsetMicFallback, "the silent-mic fallback stays off until tried on the phone")
        assertFalse(v.primeLockedOutput)
        assertFalse(v.spokenDigest)
        assertFalse(v.spokenProgressFromModel)
        assertFalse(v.adaptiveReplyVolume)
        assertEquals(SpeechOutputSource.Hermes, AppSettings().speechOutputSource)
    }

    @Test
    fun theSpeechServerAlwaysHasThePhonesVoiceBehindIt() {
        // The phone's voice switched off in Settings: still behind the speech server, never behind the others.
        assertFalse(voiceOptionsOf(AppSettings(voiceDeviceSpeech = false)).deviceSpeech)
        assertTrue(voiceOptionsOf(AppSettings(voiceDeviceSpeech = false, speechOutputSource = SpeechOutputSource.SpeechServer)).deviceSpeech)
        val on = Voice4Settings(spokenDigest = true)
        assertEquals(on, voiceOptionsOf(AppSettings(voice4 = on)).voice4)
    }

    @Test
    fun primingWaitsForTheReplyAndTheLockAndStopsWithTheTurn() = runTest {
        val player = PrimingPlayer()
        var locked = true
        val hooks = Voice4Hooks(player, DeviceLock { locked }, narrator = { null })
        val state = MutableStateFlow(chat(ChatMessage.User("u", "Deploy it"), running = true))
        val options = VoiceOptions(voice4 = Voice4Settings(primeLockedOutput = true))
        hooks.primeWhenReplyLands(backgroundScope, state, 1, options)
        runCurrent()
        assertEquals(0, player.primed)
        state.update { it.copy(messages = it.messages + ChatMessage.Assistant("a", text = "Deploying")) }
        runCurrent()
        assertEquals(1, player.primed)
        hooks.stopPriming()
        runCurrent()
        assertTrue(player.stopped >= 1)

        // Unlocked: nothing primes.
        locked = false
        val next = MutableStateFlow(chat(ChatMessage.User("u", "Again"), ChatMessage.Assistant("a", text = "Sure")))
        hooks.primeWhenReplyLands(backgroundScope, next, 1, options)
        runCurrent()
        assertEquals(1, player.primed)
    }

    @Test
    fun primingOffNeverPrimes() = runTest {
        val player = PrimingPlayer()
        val hooks = Voice4Hooks(player, DeviceLock { true }, narrator = { null })
        val state = MutableStateFlow(chat(ChatMessage.User("u", "Hi"), ChatMessage.Assistant("a", text = "Hello")))
        hooks.primeWhenReplyLands(backgroundScope, state, 1, VoiceOptions())
        runCurrent()
        assertEquals(0, player.primed)
    }

    private fun narrator(answer: String?, asked: MutableList<NarrationInput>? = null) = SpokenNarrator { _, params, _ ->
        asked?.add(NarrationInput(NarrationKind.Final, text = params["input"]!!.jsonPrimitive.content))
        answer?.let { buildJsonObject { put("text", it) } }
    }

    @Test
    fun aLongReplyIsDigestedAndAShortOneIsReadAsItIs() = runTest {
        val asked = mutableListOf<NarrationInput>()
        val hooks = Voice4Hooks(PrimingPlayer(), DeviceLock.None, narrator = { narrator("The deploy finished and everything is healthy.", asked) })
        val on = VoiceOptions(voice4 = Voice4Settings(spokenDigest = true))
        val state = chat(ChatMessage.User("u", "How did the deploy go?"), ChatMessage.Assistant("a", text = long))
        assertEquals("The deploy finished and everything is healthy.", hooks.digest(state, 1, null, on))
        assertTrue(asked.single().text!!.startsWith("User request: How did the deploy go?"))
        val short = chat(ChatMessage.User("u", "Lights?"), ChatMessage.Assistant("a", text = "They’re off."))
        assertNull(hooks.digest(short, 1, null, on))
        assertNull(hooks.digest(state, 1, null, VoiceOptions()))
        assertEquals(1, asked.size)
    }

    @Test
    fun aDigestThatFailsLeavesTheReplyAsItWas() = runTest {
        val hooks = Voice4Hooks(PrimingPlayer(), DeviceLock.None, narrator = { narrator(null) })
        val state = chat(ChatMessage.User("u", "How did it go?"), ChatMessage.Assistant("a", text = long))
        assertNull(hooks.digest(state, 1, null, VoiceOptions(voice4 = Voice4Settings(spokenDigest = true))))
    }

    @Test
    fun progressLinesAreCappedAndRememberWhatWasSaid() = runTest {
        val inputs = mutableListOf<String>()
        var n = 0
        val hooks = Voice4Hooks(PrimingPlayer(), DeviceLock.None, narrator = {
            SpokenNarrator { _, params, _ ->
                inputs += params["input"]!!.jsonPrimitive.content
                buildJsonObject { put("text", "Update ${++n}.") }
            }
        })
        val state = MutableStateFlow(chat(ChatMessage.User("u", "Research fares"), ChatMessage.Assistant("a", reasoning = "Comparing two fares"), running = true))
        val words = hooks.progressWords(state, 1, null, VoiceOptions(voice4 = Voice4Settings(spokenProgressFromModel = true)))!!
        val line = VoiceNarrationLine.Progress(VoiceProgressKind.Search, later = false)
        assertNull(words(VoiceNarrationLine.Ack(dev.hermeskotlin.core.voice.VoiceAckKind.Default)))
        val said = (1..6).map { words(line) }
        assertEquals(listOf("Update 1.", "Update 2.", "Update 3.", "Update 4.", null, null), said)
        assertTrue("Already spoken (do NOT repeat):\n- Update 1.\n- Update 2.\n- Update 3." in inputs.last(), inputs.last())
        assertTrue("Comparing two fares" in inputs.first())
        assertNull(hooks.progressWords(state, 1, null, VoiceOptions()))
    }

    @Test
    fun anApprovalAlertNamesTheDecisionOnlyWhenOn() = runTest {
        val asked = mutableListOf<NarrationInput>()
        val hooks = Voice4Hooks(PrimingPlayer(), DeviceLock.None, narrator = { narrator("I paused: shall I delete the old backups?", asked) })
        val approval = InputRequest.Approval("r1", "rm -r backups/old", "Delete the old backups", "terminal", emptyList())
        val state = chat(ChatMessage.User("u", "Tidy the disk"))
        assertEquals("I paused: shall I delete the old backups?", hooks.approvalAlert(state, approval, 1, null, VoiceOptions(voice4 = Voice4Settings(spokenProgressFromModel = true))))
        assertTrue("Pause prompt: Delete the old backups: rm -r backups/old" in asked.single().text!!)
        assertNull(hooks.approvalAlert(state, approval, 1, null, VoiceOptions()))
    }

    @Test
    fun theReplyGainIsOneWhileOffAndSofterAtNight() {
        val hooks = Voice4Hooks(PrimingPlayer(), DeviceLock.None, narrator = { null }, minuteOfDay = { 3 * 60 })
        assertEquals(1f, hooks.replyGain(AppSettings()))
        val gain = hooks.replyGain(AppSettings(voice4 = Voice4Settings(adaptiveReplyVolume = true)))
        assertTrue(gain < 0.4f, "$gain")
        // The room is heard only while it's on.
        hooks.observeLevel(VoiceOptions(), 0.3f, speech = false, appSound = false)
        assertNull(hooks.roomNoise.floor)
    }
}
