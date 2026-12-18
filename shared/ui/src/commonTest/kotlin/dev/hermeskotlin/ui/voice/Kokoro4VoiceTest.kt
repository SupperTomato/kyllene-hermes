package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.engines.KOKORO4_ON_PHONE
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** This phone in a voice chat (kokoro4): what Kokoro can't voice goes to the phone's own voice, and a failure says why. */
class Kokoro4VoiceTest {
    @Test
    fun thisPhoneHandsWhatKokoroCantToThePhonesOwnVoice() {
        // Even with the phone's-voice fallback switched off for Hermes's voice, This phone uses it.
        assertTrue(voiceOptionsOf(AppSettings(speechOutputSource = SpeechOutputSource.OnPhone, voiceDeviceSpeech = false)).deviceSpeech)
        // Hermes's voice, as before: only the switch says.
        assertFalse(voiceOptionsOf(AppSettings(voiceDeviceSpeech = false)).deviceSpeech)
    }

    @Test
    fun nothingOnThePhoneSpeakingSaysWhyInPlainWords() = runTest {
        val why = kokoro4Why(KOKORO4_ON_PHONE)
        assertNotEquals(KOKORO4_ON_PHONE, why)
        assertTrue(why.orEmpty().contains("Kokoro"))
        assertEquals("The gateway is busy.", kokoro4Why("The gateway is busy."))
        assertNull(kokoro4Why(null))
    }
}
