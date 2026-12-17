package dev.hermeskotlin.core.voice

import android.speech.RecognizerIntent
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class AndroidDeviceDictationTest {

    @Test
    fun aPickedLanguageGoesToTheRecognizer() {
        val intent = recognizerIntent("dev.herald.android", "en-US")
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
        assertEquals("en-US", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertEquals(RecognizerIntent.LANGUAGE_MODEL_FREE_FORM, intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL))
        assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        assertEquals("dev.herald.android", intent.getStringExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE))
    }

    @Test
    fun withoutOneTheRecognizerKeepsThePhonesLanguage() {
        // No EXTRA_LANGUAGE at all, not an empty one: a recognizer then takes the phone's locale, as before.
        assertFalse(recognizerIntent("dev.herald.android", null).hasExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertFalse(recognizerIntent("dev.herald.android", " ").hasExtra(RecognizerIntent.EXTRA_LANGUAGE))
    }
}
