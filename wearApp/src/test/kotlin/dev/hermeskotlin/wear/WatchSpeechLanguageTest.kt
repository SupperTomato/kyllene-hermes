package dev.hermeskotlin.wear

import android.speech.tts.TextToSpeech
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals

class WatchSpeechLanguageTest {
    @Test
    fun eachSentenceIsReadInItsOwnLanguage() {
        val pieces = watchSpokenPieces("你好。The build passed.", 3_000, preferred = listOf("zh"))
        assertEquals(listOf("你好。" to "zh", "The build passed." to "en"), pieces)
    }

    @Test
    fun aLongPhraseIsCutToWhatTheEngineTakes() {
        val pieces = watchSpokenPieces("The tests are all green and the build is done.", 20, preferred = listOf("en"))
        assertEquals(listOf("en"), pieces.map { it.second }.distinct())
        assertEquals("The tests are all green and the build is done.", pieces.joinToString("") { it.first })
    }

    @Test
    fun aLanguageTheEngineHasIsUsedElseTheWatchsOwn() {
        val own = Locale.getDefault()
        val english = watchSpeechLocale("en") { TextToSpeech.LANG_AVAILABLE }
        assertEquals(if (own.language == "en") own else Locale.forLanguageTag("en"), english)
        assertEquals(own, watchSpeechLocale("sv") { TextToSpeech.LANG_NOT_SUPPORTED })
        assertEquals(own, watchSpeechLocale(null) { TextToSpeech.LANG_AVAILABLE })
    }
}
