package dev.hermeskotlin.core.voice.engines

import android.speech.RecognizerIntent
import dev.hermeskotlin.core.voice.recognizerIntent
import dev.hermeskotlin.core.voice.recognizerOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class SpeechRecognizerChoiceTest {
    private val google = "com.google.android.googlequicksearchbox/com.google.android.voicesearch.serviceapi.GoogleRecognitionService"
    private val samsung = "com.samsung.android.bixby.agent/.asr.SamsungRecognitionService"

    @Test
    fun withNothingPickedTheDevicesOwnOrderStays() {
        assertEquals(listOf(ON_DEVICE_RECOGNIZER, google, samsung), recognizerOrder("", onDevice = true, services = listOf(google, samsung)))
        assertEquals(listOf(google, samsung), recognizerOrder("", onDevice = false, services = listOf(google, samsung)))
    }

    @Test
    fun thePickedRecognizerGoesFirstAndTheRestStayBehindIt() {
        assertEquals(listOf(samsung, ON_DEVICE_RECOGNIZER, google), recognizerOrder(samsung, onDevice = true, services = listOf(google, samsung)))
        assertEquals(listOf(ON_DEVICE_RECOGNIZER, google), recognizerOrder(ON_DEVICE_RECOGNIZER, onDevice = true, services = listOf(google)))
    }

    @Test
    fun aPickThatIsntOnThePhoneAnyMoreChangesNothing() {
        assertEquals(listOf(google), recognizerOrder(samsung, onDevice = false, services = listOf(google)))
        assertEquals(listOf(google), recognizerOrder(ON_DEVICE_RECOGNIZER, onDevice = false, services = listOf(google)))
    }

    @Test
    fun offlineIsAskedForOnlyWhenPicked() {
        assertTrue(recognizerIntent("io.github.suppertomato.luna", "en-US", offline = true).getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
        assertFalse(recognizerIntent("io.github.suppertomato.luna", "en-US").hasExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE))
    }

    @Test
    fun aLanguagePackIsFoundByItsTagOrItsLanguage() {
        assertEquals(OnDeviceLanguageStatus.Installed, onDeviceLanguageStatus("en-US", listOf("en-US"), emptyList(), listOf("en-US", "de-DE")))
        // en-GB installed serves en-US dictation.
        assertEquals(OnDeviceLanguageStatus.Installed, onDeviceLanguageStatus("en-US", listOf("en-GB"), emptyList(), emptyList()))
        assertEquals(OnDeviceLanguageStatus.Downloading, onDeviceLanguageStatus("de-DE", listOf("en-US"), listOf("de-DE"), listOf("de-DE")))
        assertEquals(OnDeviceLanguageStatus.Downloadable, onDeviceLanguageStatus("fr-FR", listOf("en-US"), emptyList(), listOf("fr-FR")))
        assertEquals(OnDeviceLanguageStatus.Unsupported, onDeviceLanguageStatus("hu-HU", listOf("en-US"), emptyList(), listOf("fr-FR")))
    }
}
