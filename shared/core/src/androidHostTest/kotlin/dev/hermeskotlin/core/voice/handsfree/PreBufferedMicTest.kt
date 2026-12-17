package dev.hermeskotlin.core.voice.handsfree

import android.speech.SpeechRecognizer
import org.robolectric.RuntimeEnvironment
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class PreBufferedMicTest {
    @Test
    fun aFailureOnTheAudioBeforeAnythingWasHeardIsTriedAgainOnTheRecognizersOwnMicrophone() {
        assertTrue(preBufferedRetry(SpeechRecognizer.ERROR_AUDIO, heardAnything = false, micSpeechMs = 0))
        assertTrue(preBufferedRetry(SpeechRecognizer.ERROR_CLIENT, heardAnything = false, micSpeechMs = 0))
    }

    @Test
    fun whatWasHeardIsNeverThrownAway() {
        assertFalse(preBufferedRetry(SpeechRecognizer.ERROR_AUDIO, heardAnything = true, micSpeechMs = 5_000))
        assertFalse(preBufferedRetry(null, heardAnything = true, micSpeechMs = 5_000))
    }

    @Test
    fun nothingWrittenDownWhileTheMicrophoneHeardTalkingMeansThePipeWasIgnored() {
        assertTrue(preBufferedRetry(SpeechRecognizer.ERROR_NO_MATCH, heardAnything = false, micSpeechMs = IGNORED_PIPE_SPEECH_MS))
        assertTrue(preBufferedRetry(null, heardAnything = false, micSpeechMs = 2_000))
    }

    @Test
    fun aQuietListenThatHeardNothingIsJustQuiet() {
        assertFalse(preBufferedRetry(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, heardAnything = false, micSpeechMs = 100))
        assertFalse(preBufferedRetry(null, heardAnything = false, micSpeechMs = 0))
    }

    @Test
    fun withoutTheMicrophonePermissionNothingOpens() {
        // The recognizer then listens with its own microphone, as before.
        assertNull(PreBufferedMic.open(RuntimeEnvironment.getApplication()))
    }
}
