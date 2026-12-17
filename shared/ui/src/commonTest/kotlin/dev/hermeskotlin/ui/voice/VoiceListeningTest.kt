package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.DictationEngine
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.LiveTranscriptPurpose
import dev.hermeskotlin.core.voice.LiveTranscription
import dev.hermeskotlin.core.voice.LiveTranscriptions
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How the voice chat and dictation listen: the gateway's live words, the pause they set, and the phone's recognizer. */
class VoiceListeningTest {

    private val gateway = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private class FakePlayer : SpeechPlayer {
        override suspend fun play(audio: SpokenAudio) = Unit
    }

    /** What the fake gateway was asked; its engine adds to it on another thread. */
    private class Requests {
        val seen = MutableStateFlow(emptyList<HttpRequestData>())
        fun uploads() = seen.value.count { it.url.encodedPath == "/api/audio/transcribe" }
    }

    /** The gateway's REST side: every request seen, and [transcript] for a recording sent up whole. */
    private fun audio(transcript: String, requests: Requests = Requests()) = AudioApi(
        createHttpClient(
            MockEngine { request ->
                requests.seen.update { it + request }
                when (request.url.encodedPath) {
                    "/api/audio/transcribe" -> respond("""{"ok":true,"transcript":"$transcript"}""", HttpStatusCode.OK, json)
                    else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
                }
            },
            PersistentCookiesStorage(InMemoryKeyValueStore()),
        ),
    )

    /** A chat that never connects: these voice chats end before anything is sent. */
    private fun TestScope.offlineSession(): ChatSession {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        val http = createHttpClient(MockEngine { error("no REST in this test") }, cookies)
        val connection = GatewayConnection(AuthApi(http, cookies), { _, _ -> error("not connecting") }, backgroundScope)
        return ChatSession(gateway, null, null, connection, SessionsApi(http), backgroundScope)
    }

    /**
     * Hears nothing in its first [quiet] listens, then speech, handing over what it hears as it hears it, as the
     * phone's recorder does: a moment before the first word ([1]), the word's start ([2]), and the rest ([3]).
     */
    private class LiveRecorder(private val quiet: Int = 0) : VoiceRecorder {
        var listens = 0
        val activities = mutableListOf<VoiceActivity>()
        var focusHeld = 0
        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording =
            error("Every listen hands its audio over live.")

        override suspend fun recordLive(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit, onAudio: (ByteArray) -> Unit): Recording {
            activities += activity
            val speaks = listens++ >= quiet
            onAudio(byteArrayOf(1))
            if (!speaks) return Recording(byteArrayOf(1), "audio/wav", heardSpeech = false)
            onAudio(byteArrayOf(2))
            onSpeech()
            onAudio(byteArrayOf(3))
            return Recording(byteArrayOf(1, 2, 3), "audio/wav", heardSpeech = true)
        }

        override fun holdAudioFocus(): () -> Unit {
            focusHeld++
            return { focusHeld-- }
        }

        override fun finish() = Unit
    }

    /** Writes down [words] from what it's sent, saying [partials] first; a gateway that can't when they're null. */
    private class FakeLiveTranscriptions(private val words: String?, private val partials: List<String> = emptyList()) : LiveTranscriptions {
        var opened = 0
        val purposes = mutableListOf<LiveTranscriptPurpose>()
        val heard = mutableListOf<Byte>()
        override suspend fun open(
            url: GatewayUrl,
            profile: String?,
            sampleRate: Int,
            purpose: LiveTranscriptPurpose,
            onPartial: (String) -> Unit,
            onEnd: () -> Unit,
        ): LiveTranscription? {
            opened++
            purposes += purpose
            if (words == null) return null
            return object : LiveTranscription {
                override suspend fun send(pcm: ByteArray) {
                    heard += pcm.toList()
                }

                override suspend fun finish(): String {
                    partials.forEach(onPartial)
                    return words
                }

                override suspend fun close() = Unit
            }
        }
    }

    private fun listening(live: LiveTranscriptions?, settings: AppSettings = AppSettings()) =
        VoiceListening(live, MutableStateFlow(settings))

    @Test
    fun theVoiceChatWritesDownWhatsSaidWhileItsSaid() = runTest {
        val requests = Requests()
        val live = FakeLiveTranscriptions("Stop.")
        val recorder = LiveRecorder(quiet = 1)
        val voice = VoiceController(audio("unused", requests), recorder, FakePlayer(), backgroundScope, backgroundScope, listening = listening(live))

        voice.startChat(offlineSession(), gateway, null)

        voice.chat.first { it.phase == VoicePhase.Off }
        assertEquals(2, recorder.listens)
        // Only the listen someone spoke in was sent, from the moment before the first word, as a voice chat's.
        assertEquals(1, live.opened)
        assertEquals(listOf(LiveTranscriptPurpose.Conversation), live.purposes)
        assertEquals(listOf<Byte>(1, 2, 3), live.heard)
        // Its words came back over the socket ("stop", which ended the chat): nothing went up whole.
        assertEquals(0, requests.uploads())
        // The music stayed paused for the whole chat, and came back once it ended.
        assertEquals(0, recorder.focusHeld)
    }

    @Test
    fun whereTheGatewayCantWriteItDownLiveTheRecordingGoesUpWhole() = runTest {
        val requests = Requests()
        val live = FakeLiveTranscriptions(null)
        val voice = VoiceController(audio("Stop.", requests), LiveRecorder(), FakePlayer(), backgroundScope, backgroundScope, listening = listening(live))

        voice.startChat(offlineSession(), gateway, null)

        voice.chat.first { it.phase == VoicePhase.Off }
        assertEquals(1, live.opened)
        assertEquals(1, requests.uploads())
    }

    @Test
    fun liveWordsTurnedOffSendTheRecordingUpWhole() = runTest {
        val requests = Requests()
        val live = FakeLiveTranscriptions("Never asked.")
        val voice = VoiceController(
            audio("Stop.", requests), LiveRecorder(), FakePlayer(), backgroundScope, backgroundScope,
            listening = listening(live, AppSettings(listenLiveWords = false)),
        )

        voice.startChat(offlineSession(), gateway, null)

        voice.chat.first { it.phase == VoicePhase.Off }
        assertEquals(0, live.opened)
        assertEquals(1, requests.uploads())
    }

    /** With live words, the pause that sends the turn follows them; without, it's the one picked, as before. */
    @Test
    fun thePauseFollowsTheWordsOnlyWhereThereAreLiveWords() = runTest {
        val withWords = LiveRecorder()
        VoiceController(audio("unused"), withWords, FakePlayer(), backgroundScope, backgroundScope, listening = listening(FakeLiveTranscriptions("Stop.")))
            .also { it.startChat(offlineSession(), gateway, null) }
            .chat.first { it.phase == VoicePhase.Off }
        assertNotNull(withWords.activities.single().endpoint)

        val noSmartPause = LiveRecorder()
        VoiceController(
            audio("unused"), noSmartPause, FakePlayer(), backgroundScope, backgroundScope,
            listening = listening(FakeLiveTranscriptions("Stop."), AppSettings(listenSmartPause = false)),
        ).also { it.startChat(offlineSession(), gateway, null) }.chat.first { it.phase == VoicePhase.Off }
        assertNull(noSmartPause.activities.single().endpoint)

        val noWords = LiveRecorder()
        VoiceController(audio("Stop."), noWords, FakePlayer(), backgroundScope, backgroundScope, listening = listening(null))
            .also { it.startChat(offlineSession(), gateway, null) }
            .chat.first { it.phase == VoicePhase.Off }
        assertNull(noWords.activities.single().endpoint)
    }

    @Test
    fun gatewayDictationShowsTheWordsAsTheyreSaid() = runTest {
        val requests = Requests()
        val live = FakeLiveTranscriptions("Deploy the site.", partials = listOf("deploy", "deploy the site"))
        val voice = VoiceController(audio("unused", requests), LiveRecorder(), FakePlayer(), backgroundScope, backgroundScope, listening = listening(live))
        val partials = mutableListOf<String>()
        val text = CompletableDeferred<String>()

        voice.startDictation(gateway, "work", DictationEngine.Gateway, onPartial = { partials += it }) { text.complete(it) }

        assertEquals("Deploy the site.", text.await())
        assertEquals(listOf("deploy", "deploy the site"), partials)
        assertEquals(listOf(LiveTranscriptPurpose.Dictation), live.purposes)
        assertEquals(0, requests.uploads())
    }

    @Test
    fun gatewayDictationWithoutLiveWordsUploadsAsBefore() = runTest {
        val requests = Requests()
        val voice = VoiceController(audio("deploy the site", requests), LiveRecorder(), FakePlayer(), backgroundScope, backgroundScope, listening = listening(FakeLiveTranscriptions(null)))
        val text = CompletableDeferred<String>()

        voice.startDictation(gateway, "work", DictationEngine.Gateway) { text.complete(it) }

        assertEquals("deploy the site", text.await())
        assertEquals(1, requests.uploads())
    }

    /** Set to, the voice chat listens with the phone's own recognizer, in the dictation language, and sends nothing up. */
    @Test
    fun theVoiceChatCanListenWithThePhonesOwnRecognizer() = runTest {
        val requests = Requests()
        val languages = mutableListOf<String?>()
        val device = object : DeviceDictation {
            override fun available() = true
            override suspend fun listen(language: String?, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): String {
                languages += language
                onPartial("stop")
                return "Stop."
            }

            override fun finish() = Unit
        }
        val recorder = LiveRecorder()
        val voice = VoiceController(
            audio("unused", requests), recorder, FakePlayer(), backgroundScope, backgroundScope, deviceDictation = device,
            listening = listening(FakeLiveTranscriptions("unused"), AppSettings(listenVoiceChatOnDevice = true, dictationLanguage = "zh-CN")),
        )

        voice.startChat(offlineSession(), gateway, null)

        voice.chat.first { it.phase == VoicePhase.Off }
        assertEquals(listOf<String?>("zh-CN"), languages)
        assertEquals(0, recorder.listens)
        assertEquals(0, requests.uploads())
    }

    /** Off by default: the phone's recognizer is for dictation only, as before. */
    @Test
    fun theVoiceChatListensWithTheRecordingByDefault() = runTest {
        var asked = 0
        val device = object : DeviceDictation {
            override fun available() = true
            override suspend fun listen(language: String?, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): String {
                asked++
                return "Stop."
            }

            override fun finish() = Unit
        }
        val recorder = LiveRecorder()
        val voice = VoiceController(audio("Stop."), recorder, FakePlayer(), backgroundScope, backgroundScope, deviceDictation = device, listening = listening(null))

        voice.startChat(offlineSession(), gateway, null)

        voice.chat.first { it.phase == VoicePhase.Off }
        assertEquals(0, asked)
        assertTrue(recorder.listens == 1)
    }
}
