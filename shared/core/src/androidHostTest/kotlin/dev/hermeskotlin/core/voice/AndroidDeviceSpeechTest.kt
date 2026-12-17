package dev.hermeskotlin.core.voice

import android.speech.tts.TextToSpeech
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidDeviceSpeechTest {

    @Test
    fun theAppsLanguageWhenTheEngineHasIt() {
        assertEquals(Locale.GERMANY, deviceSpeechLocale(Locale.GERMANY) { TextToSpeech.LANG_COUNTRY_AVAILABLE })
        assertEquals(Locale.GERMANY, deviceSpeechLocale(Locale.GERMANY) { TextToSpeech.LANG_AVAILABLE })
    }

    @Test
    fun englishWhereItHasntOrItsDataIsMissing() {
        assertEquals(Locale.US, deviceSpeechLocale(Locale("hu", "HU")) { TextToSpeech.LANG_NOT_SUPPORTED })
        assertEquals(Locale.US, deviceSpeechLocale(Locale("hu", "HU")) { TextToSpeech.LANG_MISSING_DATA })
    }
}
