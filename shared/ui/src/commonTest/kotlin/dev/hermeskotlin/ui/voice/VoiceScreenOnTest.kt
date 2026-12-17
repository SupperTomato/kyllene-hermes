package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceScreenOnTest {

    private val listening = VoiceChatState(VoicePhase.Listening)

    @Test
    fun aVoiceChatKeepsTheScreenOnByDefault() {
        assertTrue(voiceKeepsScreenOn(listening, DictationState(), AppSettings()))
        assertTrue(voiceKeepsScreenOn(listening.copy(phase = VoicePhase.Thinking), DictationState(), AppSettings()))
    }

    @Test
    fun theSwitchLetsTheScreenSleepThroughAVoiceChat() {
        assertFalse(voiceKeepsScreenOn(listening, DictationState(), AppSettings(voiceKeepScreenOn = false)))
    }

    @Test
    fun dictatingKeepsItOnWhateverTheSwitchSays() {
        assertTrue(voiceKeepsScreenOn(VoiceChatState(), DictationState(recording = true), AppSettings(voiceKeepScreenOn = false)))
        // Once it's being written down nobody is talking into the phone any more.
        assertFalse(voiceKeepsScreenOn(VoiceChatState(), DictationState(transcribing = true), AppSettings()))
    }

    @Test
    fun nothingGoingOnLetsItSleep() {
        assertFalse(voiceKeepsScreenOn(VoiceChatState(), DictationState(), AppSettings()))
    }
}
