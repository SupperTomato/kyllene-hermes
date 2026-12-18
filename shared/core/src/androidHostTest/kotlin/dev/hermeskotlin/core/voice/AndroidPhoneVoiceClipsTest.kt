package dev.hermeskotlin.core.voice

import android.speech.tts.TextToSpeech
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The voice the phone's own clips are written in (voicefix4): the clip's own language where the engine has it, else the
 * app's, else English. Robolectric can't write speech, so the clip maker itself waits for the phone.
 */
class AndroidPhoneVoiceClipsTest {
    @Test
    fun theClipsOwnLanguageWhenTheEngineHasIt() {
        val engineHas = setOf("de", "en")
        val available: (Locale) -> Int = { if (it.language in engineHas) TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED }
        assertEquals("de", phoneClipLocale("de", Locale.US, available).language)
    }

    @Test
    fun theAppsLanguageThenEnglishWhereItHasntOrNothingWasRecognised() {
        val onlyFrench: (Locale) -> Int = { if (it.language == "fr") TextToSpeech.LANG_COUNTRY_AVAILABLE else TextToSpeech.LANG_MISSING_DATA }
        assertEquals(Locale.FRANCE, phoneClipLocale("hu", Locale.FRANCE, onlyFrench))
        assertEquals(Locale.FRANCE, phoneClipLocale(null, Locale.FRANCE, onlyFrench))
        assertEquals(Locale.US, phoneClipLocale("hu", Locale("hu", "HU")) { TextToSpeech.LANG_NOT_SUPPORTED })
        assertEquals(Locale.US, phoneClipLocale("", Locale("hu", "HU")) { TextToSpeech.LANG_NOT_SUPPORTED })
    }
}
