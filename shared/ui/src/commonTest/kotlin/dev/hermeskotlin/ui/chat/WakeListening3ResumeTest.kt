package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.WakeListening3Settings
import dev.hermeskotlin.ui.voice.VoiceChatState
import dev.hermeskotlin.ui.voice.VoicePhase
import dev.hermeskotlin.ui.voice.WakeListening3Phrases
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WakeListening3ResumeTest {
    private val voice = MutableStateFlow(VoiceChatState())
    private val chat = MutableStateFlow(ChatState(storedSessionId = "s1"))

    @Test
    fun aVoiceChatThatEndsCleanlyAfterAnAnswerIsBookmarked() = runTest {
        val end = async { wakeListening3CleanEnd(voice, chat) }
        runCurrent()
        voice.value = VoiceChatState(VoicePhase.Listening)
        runCurrent()
        chat.value = chat.value.copy(running = true)
        runCurrent()
        chat.value = chat.value.copy(running = false)
        runCurrent()
        voice.value = VoiceChatState(VoicePhase.Off)
        assertEquals("s1", end.await())
    }

    @Test
    fun oneHermesNeverAnsweredInIsNotBookmarked() = runTest {
        val end = async { wakeListening3CleanEnd(voice, chat) }
        runCurrent()
        voice.value = VoiceChatState(VoicePhase.Listening)
        runCurrent()
        voice.value = VoiceChatState(VoicePhase.Off)
        assertNull(end.await())
    }

    @Test
    fun oneThatEndedOnAnErrorIsNotBookmarked() = runTest {
        val end = async { wakeListening3CleanEnd(voice, chat) }
        runCurrent()
        voice.value = VoiceChatState(VoicePhase.Listening)
        runCurrent()
        chat.value = chat.value.copy(running = true)
        runCurrent()
        chat.value = chat.value.copy(running = false)
        runCurrent()
        voice.value = VoiceChatState(VoicePhase.Off, error = "The microphone isn't available.")
        assertNull(end.await())
    }

    @Test
    fun oneThatNeverStartsIsLetGo() = runTest {
        val end = async { wakeListening3CleanEnd(voice, chat, startWithinMs = 1_000) }
        advanceTimeBy(1_500)
        assertNull(end.await())
    }

    @Test
    fun bookmarksAreKeptPerGatewayAndProfile() {
        assertEquals("https://gw.test", wakeListening3ResumeKey("https://gw.test", null))
        assertEquals("https://gw.test#work", wakeListening3ResumeKey("https://gw.test", "work"))
    }

    @Test
    fun theResumePhraseIsToldApartFromThePlainOneItContains() {
        val on = AppSettings(wakePhrases = "Hermes", wakeListening3 = WakeListening3Settings(wakeResume = true))
        val resume = WakeListening3Phrases.resume(on)
        assertTrue(WakeListening3Phrases.isResume("Resume Hermes", resume))
        assertTrue(WakeListening3Phrases.isResume("hey continue Hermes", resume))
        assertFalse(WakeListening3Phrases.isResume("Hermes", resume))
        // Off: nothing listened for, nothing told apart.
        assertEquals(emptyList(), WakeListening3Phrases.resume(AppSettings()))
    }
}
