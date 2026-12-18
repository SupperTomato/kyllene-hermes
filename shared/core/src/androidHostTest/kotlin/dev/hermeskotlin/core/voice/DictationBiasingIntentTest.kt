package dev.hermeskotlin.core.voice

import android.speech.RecognizerIntent
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class DictationBiasingIntentTest {

    @After
    fun none() {
        DictationBiasing.terms = emptyList()
    }

    @Test
    fun theWordsToExpectGoToTheRecognizer() {
        DictationBiasing.terms = listOf("Kubeflow", "Grafana")
        val intent = recognizerIntent("io.github.suppertomato.luna", "en-US")
        assertEquals(arrayListOf("Kubeflow", "Grafana"), intent.getStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS))
    }

    @Test
    fun withNoneNothingIsPassed() {
        assertFalse(recognizerIntent("io.github.suppertomato.luna", null).hasExtra(RecognizerIntent.EXTRA_BIASING_STRINGS))
    }
}
