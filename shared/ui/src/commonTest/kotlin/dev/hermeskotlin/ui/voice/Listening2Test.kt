package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.DictationEngine
import dev.hermeskotlin.core.settings.InMemoryBlobFile
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.DictationClipStore
import dev.hermeskotlin.core.voice.DictationClips
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.voice.isVoiceStopCommand
import dev.hermeskotlin.core.voice.wav
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * How dictation and the voice chat listen, round 2: a gateway dictation's recording kept when it can't be written down,
 * the words dictation is finished with, the profile's stop phrases and submit mode, and the controls that keep a chat.
 */
class Listening2Test {

    private val gateway = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @AfterTest
    fun forget() = Listening2.forgetGatewaySettings()

    private class SilentPlayer : SpeechPlayer {
        override suspend fun play(audio: SpokenAudio) = Unit
    }

    /** Hears a few seconds of speech each time, as a WAV. */
    private class SpeakingRecorder : VoiceRecorder {
        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording {
            onSpeech()
            return Recording(wav(ByteArray(16_000 * 2 * 3), 16_000), "audio/wav", heardSpeech = true)
        }

        override fun finish() = Unit
    }

    /** The gateway's REST side: [transcribe] answers each upload in turn, the last one again after that. */
    private fun audio(vararg transcribe: Pair<HttpStatusCode, String>): AudioApi {
        var upload = 0
        return AudioApi(
            createHttpClient(
                MockEngine { request ->
                    when (request.url.encodedPath) {
                        "/api/audio/transcribe" -> {
                            val (status, body) = transcribe[minOf(upload++, transcribe.lastIndex)]
                            respond(body, status, json)
                        }
                        else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
                    }
                },
                PersistentCookiesStorage(InMemoryKeyValueStore()),
            ),
        )
    }

    private fun clips(): DictationClips {
        val files = mutableMapOf<String, InMemoryBlobFile>()
        return DictationClips(DictationClipStore({ id -> files.getOrPut(id) { InMemoryBlobFile() } }, InMemoryKeyValueStore()), retryDelaysMs = listOf(1_000))
    }

    private fun listening(settings: AppSettings = AppSettings()) = VoiceListening(null, MutableStateFlow(settings))

    @Test
    fun aDictationTheGatewayCouldntWriteDownIsKeptForRetry() = runTest {
        val clips = clips()
        val voice = VoiceController(
            audio(HttpStatusCode.ServiceUnavailable to """{"detail":"Speech-to-text is restarting"}"""),
            SpeakingRecorder(), SilentPlayer(), backgroundScope, backgroundScope, listening = listening(),
        ).also { it.dictationClips = clips }

        voice.startDictation(gateway, "work", DictationEngine.Gateway) { error("nothing was written down") }

        voice.dictation.first { it.error != null }
        // Tried again quietly once, then left over the composer.
        val kept = clips.offered(gateway.value, "work").first { it.isNotEmpty() }.single()
        assertEquals(2, kept.attempts)
        assertEquals(3_000, kept.millis)

        // Retry, once the gateway is back: its words, and the recording goes once they're in the draft.
        val words = clips.retry(kept) { _, _ -> dev.hermeskotlin.core.network.ApiResult.Success("deploy the site") }
        assertEquals(dev.hermeskotlin.core.network.ApiResult.Success("deploy the site"), words)
    }

    @Test
    fun aDictationWrittenDownLetsItsRecordingGo() = runTest {
        val clips = clips()
        val voice = VoiceController(
            audio(HttpStatusCode.ServiceUnavailable to """{"detail":"down"}""", HttpStatusCode.OK to """{"ok":true,"transcript":"deploy the site"}"""),
            SpeakingRecorder(), SilentPlayer(), backgroundScope, backgroundScope, listening = listening(),
        ).also { it.dictationClips = clips }
        val text = CompletableDeferred<String>()

        voice.startDictation(gateway, null, DictationEngine.Gateway) { text.complete(it) }

        // The brief gap was ridden out quietly.
        assertEquals("deploy the site", text.await())
        voice.dictation.first { !it.active }
        assertTrue(clips.clips.value.isEmpty())
    }

    @Test
    fun dictationIsFinishedWithTheRulesAndTheKnownWordsSettingsAskFor() = runTest {
        val raw = "um, restart grafana at 2, actually 3"
        assertEquals(raw, Listening2.finish(raw, AppSettings()))
        assertEquals("Restart grafana at 3", Listening2.finish(raw, AppSettings(listen2CleanUp = true)))
        assertEquals("Restart Grafana at 3", Listening2.finish(raw, AppSettings(listen2CleanUp = true, listen2KnownWords = "Grafana, Kubeflow")))
        // A dictation of nothing but fillers keeps what was said rather than writing nothing.
        assertEquals("Um.", Listening2.finish("Um.", AppSettings(listen2CleanUp = true)))
        assertEquals(listOf("Grafana", "Kubeflow"), Listening2.knownWords(" Grafana ,Kubeflow,, "))
    }

    @Test
    fun theProfilesStopPhrasesAndSubmitModeAreRead() = runTest {
        var reads = 0
        val config = ConfigApi(
            createHttpClient(
                MockEngine {
                    reads++
                    respond("""{"voice":{"stop_phrases":["отбой"],"submit_mode":"direct","max_recording_seconds":30}}""", HttpStatusCode.OK, json)
                },
                PersistentCookiesStorage(InMemoryKeyValueStore()),
            ),
        )
        assertNull(Listening2.gatewaySettings(gateway, "work"))
        assertFalse(isVoiceStopCommand("Отбой!"))

        val read = assertNotNull(Listening2.refreshGatewaySettings(gateway, "work", config))
        assertTrue(read.submitDirect)
        assertEquals(30_000L, Listening2.gatewaySettings(gateway, "work")?.maxRecordingMs)
        assertTrue(isVoiceStopCommand("Отбой!"))
        // Read again within the minute: from what was read.
        Listening2.refreshGatewaySettings(gateway, "work", config)
        assertEquals(1, reads)
    }

    /** "Cancel that task" and "stop talking" keep the chat listening; nothing is sent, and "stop" then ends it. */
    @Test
    fun theControlPhrasesKeepTheVoiceChatGoing() = runTest {
        val said = ArrayDeque(listOf("Cancel that task.", "Stop talking!", "Stop."))
        var listens = 0
        val device = object : DeviceDictation {
            override fun available() = true
            override suspend fun listen(language: String?, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): String {
                listens++
                return said.removeFirst()
            }

            override fun finish() = Unit
        }
        val voice = VoiceController(
            audio(HttpStatusCode.OK to """{"ok":true,"transcript":"unused"}"""), SpeakingRecorder(), SilentPlayer(),
            backgroundScope, backgroundScope, deviceDictation = device,
            listening = listening(AppSettings(listenVoiceChatOnDevice = true)),
        )

        voice.startChat(offlineSession(), gateway, null)

        val ended = voice.chat.first { it.phase == VoicePhase.Off }
        assertEquals(3, listens)
        // An offline chat would have failed to send either one.
        assertNull(ended.error)
    }

    /** A chat that never connects: a prompt sent to it fails. */
    private fun TestScope.offlineSession(): ChatSession {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        val http = createHttpClient(MockEngine { error("no REST in this test") }, cookies)
        val connection = GatewayConnection(AuthApi(http, cookies), { _, _ -> error("not connecting") }, backgroundScope)
        return ChatSession(gateway, null, null, connection, SessionsApi(http), backgroundScope)
    }
}
