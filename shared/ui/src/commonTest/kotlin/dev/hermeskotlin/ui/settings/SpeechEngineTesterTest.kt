package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.DeviceSpeech
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.voice.engines.SpeechEngineUsed
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeechEngineTesterTest {
    private val gateway = GatewayUrl.parse("https://hermes.example.test")

    private class Mic(private val heard: Boolean = true, private val fails: Boolean = false) : VoiceRecorder {
        var asked: VoiceActivity? = null
        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording {
            asked = activity
            if (fails) error("The microphone is busy.")
            onLevel(0.4f)
            return Recording(byteArrayOf(1, 2), "audio/wav", heardSpeech = heard)
        }
        override fun finish() = Unit
    }

    private class Speaker(private val device: Boolean = false) : SpeechPlayer, DeviceSpeech {
        val played = mutableListOf<SpokenAudio>()
        var said: String? = null
        override suspend fun play(audio: SpokenAudio) {
            played += audio
        }
        override suspend fun speakOnDevice(text: String): Boolean {
            said = text
            return device
        }
    }

    private fun api(status: HttpStatusCode = HttpStatusCode.OK, body: String) = AudioApi(createHttpClient(MockEngine {
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }))

    private fun TestScope.tester(api: AudioApi, mic: VoiceRecorder? = Mic(), speaker: SpeechPlayer? = Speaker()) =
        SpeechEngineTester(api, mic, speaker, engines = null, scope = backgroundScope)

    /** Waits out the test under way: the recording, the gateway (a mock on its own thread) and the player. */
    private suspend fun StateFlow<SpeechTestState>.settled() = first {
        it !is SpeechTestState.Listening && it != SpeechTestState.Working && it != SpeechTestState.Speaking && it != SpeechTestState.Idle
    }

    @Test
    fun aFewSecondsAreWrittenDownAndShown() = runTest {
        val mic = Mic()
        val tester = tester(api(body = """{"transcript":"testing one two"}"""), mic)
        tester.testRecognition(gateway, null)
        tester.recognition.settled()
        assertEquals(SpeechTestState.Heard("testing one two", SpeechEngineUsed.Hermes), tester.recognition.value)
        // A short test: six seconds at most.
        assertEquals(6_000, mic.asked?.maxMs)
    }

    @Test
    fun silenceSaysNothingWasHeardWithoutAskingTheGateway() = runTest {
        var asked = false
        val api = AudioApi(createHttpClient(MockEngine { asked = true; respond("{}") }))
        val tester = tester(api, Mic(heard = false))
        tester.testRecognition(gateway, null)
        tester.recognition.settled()
        assertEquals(SpeechTestState.Failed(SpeechTestProblem.NothingHeard), tester.recognition.value)
        assertTrue(!asked)
    }

    @Test
    fun aProviderThatFailsIsNamedWithItsOwnWords() = runTest {
        val tester = tester(api(HttpStatusCode.BadRequest, """{"detail":"No STT provider configured"}"""))
        tester.testRecognition(gateway, null)
        tester.recognition.settled()
        assertEquals(SpeechTestState.Failed(SpeechTestProblem.Setup, "No STT provider configured", 400), tester.recognition.value)
    }

    @Test
    fun aBusyMicrophoneOrARefusedOneSaysSo() = runTest {
        val tester = tester(api(body = "{}"), Mic(fails = true))
        tester.testRecognition(gateway, null)
        tester.recognition.settled()
        assertEquals(SpeechTestProblem.Microphone, (tester.recognition.value as SpeechTestState.Failed).problem)
        tester.microphoneDenied()
        assertEquals(SpeechTestState.Failed(SpeechTestProblem.MicrophoneDenied), tester.recognition.value)
    }

    @Test
    fun theSampleIsVoicedAndPlayed() = runTest {
        val speaker = Speaker()
        val tester = tester(api(body = """{"data_url":"data:audio/mpeg;base64,AAAA","mime_type":"audio/mpeg"}"""), speaker = speaker)
        tester.testReadAloud(gateway, null, "This is how your replies will sound.")
        tester.readAloud.settled()
        assertEquals(SpeechTestState.Played(SpeechEngineUsed.Hermes), tester.readAloud.value)
        assertEquals("audio/mpeg", speaker.played.single().mimeType)
    }

    @Test
    fun whereTheGatewayCantVoiceItThePhonesVoiceDoesAndSaysWhy() = runTest {
        val speaker = Speaker(device = true)
        val tester = tester(api(HttpStatusCode.BadRequest, """{"detail":"TTS key rejected"}"""), speaker = speaker)
        tester.testReadAloud(gateway, null, "Sample.")
        tester.readAloud.settled()
        assertEquals(SpeechTestState.PlayedOnDevice(SpeechTestState.Failed(SpeechTestProblem.Setup, "TTS key rejected", 400)), tester.readAloud.value)
        assertEquals("Sample.", speaker.said)
    }

    @Test
    fun failuresAreSortedByWhatTheUserCanDo() {
        assertEquals(SpeechTestProblem.SignIn, speechTestFailure(ApiResult.SessionExpired).problem)
        assertEquals(SpeechTestProblem.SignIn, speechTestFailure(ApiResult.Failed(403, "no")).problem)
        assertEquals(SpeechTestProblem.RateLimited, speechTestFailure(ApiResult.RateLimited).problem)
        assertEquals(SpeechTestProblem.Unreachable, speechTestFailure(ApiResult.Unavailable("offline")).problem)
        assertEquals(SpeechTestProblem.Setup, speechTestFailure(ApiResult.Failed(503, "no key")).problem)
        assertEquals(SpeechTestState.Failed(SpeechTestProblem.Gateway, "boom", 500), speechTestFailure(ApiResult.Failed(500, "boom")))
    }
}
