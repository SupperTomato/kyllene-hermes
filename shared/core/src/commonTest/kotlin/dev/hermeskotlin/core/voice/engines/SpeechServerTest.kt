package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.settings.Voice4Settings
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.SpeechStreamEvent
import dev.hermeskotlin.core.voice.wav
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechServerTest {
    private val address = "http://speech.fixture.example:8880"
    private val gateway = GatewayUrl.parse("https://gateway.fixture.example")
    private val pcm = ByteArray(4_800) { (it % 7).toByte() }

    @Test
    fun theEndpointIsBuiltFromWhatWasTyped() {
        assertEquals("http://speech.fixture.example:8880/v1/audio/speech", speechServerEndpoint("speech.fixture.example:8880"))
        assertEquals("http://speech.fixture.example:8880/v1/audio/speech", speechServerEndpoint("http://speech.fixture.example:8880/"))
        assertEquals("https://speech.fixture.example/v1/audio/speech", speechServerEndpoint("https://speech.fixture.example/v1"))
        assertEquals("https://speech.fixture.example/api/v1/audio/speech", speechServerEndpoint("https://speech.fixture.example/api/v1/audio/speech"))
        assertNull(speechServerEndpoint("  "))
    }

    @Test
    fun credentialsLiveInTheStoreAndNeverPrint() = runTest {
        val store = InMemoryKeyValueStore()
        val credentials = SpeechServerCredentials(store)
        assertNull(credentials.load())
        credentials.save(" $address ", " sk-fixture ")
        assertEquals(address, store.get(SpeechServerCredentials.ADDRESS_KEY))
        assertEquals("sk-fixture", store.get(SpeechServerCredentials.KEY_KEY))
        val loaded = SpeechServerCredentials(store).load()!!
        assertEquals("sk-fixture", loaded.key)
        assertFalse("fixture" in loaded.toString())
        // Settings hold no address and no key: only the model and the voice.
        assertFalse(Voice4Settings().toString().contains("fixture"))
        credentials.save("", "ignored")
        assertNull(store.get(SpeechServerCredentials.ADDRESS_KEY))
        assertNull(store.get(SpeechServerCredentials.KEY_KEY))
        assertNull(credentials.load())
    }

    @Test
    fun theWavReaderTakesAHeaderSplitAnywhere() {
        val file = wav(pcm, 24_000, 1)
        for (cut in listOf(1, 3, 11, 20, 43, 44, 45, 1_000)) {
            var start: Pair<Int, Int>? = null
            val out = ArrayList<Byte>()
            val reader = WavStreamReader({ r, c -> start = r to c }, { out.addAll(it.toList()) })
            reader.feed(file.copyOfRange(0, cut))
            reader.feed(file.copyOfRange(cut, file.size))
            assertEquals(24_000 to 1, start, "cut at $cut")
            assertContentEquals(pcm, out.toByteArray(), "cut at $cut")
        }
    }

    @Test
    fun aStreamingHeaderWithNoLengthStillPlays() {
        val file = wav(pcm, 22_050, 1)
        // A streaming server writes 0xFFFFFFFF for the data chunk's length.
        for (i in 40..43) file[i] = 0xFF.toByte()
        val out = ArrayList<Byte>()
        val reader = WavStreamReader({ _, _ -> }, { out.addAll(it.toList()) })
        reader.feed(file)
        assertContentEquals(pcm, out.toByteArray())
    }

    @Test
    fun somethingElseIsNotAWav() {
        val reader = WavStreamReader({ _, _ -> }, { })
        reader.feed(byteArrayOf(0x49, 0x44, 0x33, 4, 0, 0))
        assertTrue(reader.notWav)
        assertEquals(6, reader.takeUnread().size)
    }

    private fun engines(
        source: SpeechOutputSource = SpeechOutputSource.SpeechServer,
        voice4: Voice4Settings = Voice4Settings(speechServerModel = "kokoro", speechServerVoice = "af_heart"),
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ): Pair<SpeechEngines, SpeechServerCredentials> {
        val credentials = SpeechServerCredentials(InMemoryKeyValueStore())
        val client = createHttpClient(MockEngine { handler(it) })
        val engines = SpeechEngines(
            prefs = { AppSettings(speechOutputSource = source, voice4 = voice4) },
            server = SpeechServerSpeech { client },
            serverCredentials = credentials,
        )
        return engines to credentials
    }

    @Test
    fun aReplyIsAskedForAsWavWithTheKeyModelAndVoice() = runTest {
        var seen: HttpRequestData? = null
        val (engines, credentials) = engines { request ->
            seen = request
            respond(wav(pcm, 24_000, 1), headers = headersOf(HttpHeaders.ContentType, "audio/wav"))
        }
        credentials.save(address, "sk-fixture")
        val audio = engines.speak(gateway, "Hello there.")!!
        assertEquals("audio/wav", audio.mimeType)
        assertContentEquals(pcm, audio.bytes.copyOfRange(44, audio.bytes.size))
        assertEquals(SpeechEngineUsed.SpeechServer, engines.lastOutput)
        val request = seen!!
        assertEquals("$address/v1/audio/speech", request.url.toString())
        assertEquals("Bearer sk-fixture", request.headers[HttpHeaders.Authorization])
        val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
        assertEquals("kokoro", body["model"]!!.jsonPrimitive.content)
        assertEquals("af_heart", body["voice"]!!.jsonPrimitive.content)
        assertEquals("wav", body["response_format"]!!.jsonPrimitive.content)
        assertEquals("Hello there.", body["input"]!!.jsonPrimitive.content)
    }

    @Test
    fun noKeyNoAuthorizationAndAnMp3AnswerIsKeptWhole() = runTest {
        var auth: String? = "unset"
        val mp3 = byteArrayOf(0x49, 0x44, 0x33, 1, 2, 3)
        val (engines, credentials) = engines(voice4 = Voice4Settings()) { request ->
            auth = request.headers[HttpHeaders.Authorization]
            respond(mp3, headers = headersOf(HttpHeaders.ContentType, "audio/mpeg"))
        }
        credentials.save(address, "")
        val audio = engines.speak(gateway, "Hi.")!!
        assertNull(auth)
        assertEquals("audio/mpeg", audio.mimeType)
        assertContentEquals(mp3, audio.bytes)
    }

    @Test
    fun aFailingServerIsLeftForTheMinuteAndTheGatewayIsNeverAsked() = runTest {
        var serverCalls = 0
        var gatewayCalls = 0
        val (engines, credentials) = engines { request ->
            if ("fixture.example:8880" in request.url.toString()) serverCalls++ else gatewayCalls++
            respondError(HttpStatusCode.ServiceUnavailable)
        }
        credentials.save(address, "")
        val audio = AudioApi(createHttpClient(MockEngine { gatewayCalls++; respondError(HttpStatusCode.OK) }), engines)
        val first = audio.speak(gateway, "Hello.", null)
        assertIs<ApiResult.Failed>(first)
        assertEquals(1, serverCalls)
        // Resting: the next ask fails at once, for the phone's own voice, without a call.
        assertIs<ApiResult.Failed>(audio.speak(gateway, "Hello again.", null))
        assertEquals(1, serverCalls)
        assertEquals(0, gatewayCalls)
        engines.retryNow()
        audio.speak(gateway, "Once more.", null)
        assertEquals(2, serverCalls)
    }

    @Test
    fun noAddressMeansThePhonesVoiceNotTheGateways() = runTest {
        var gatewayCalls = 0
        val (engines, _) = engines { respondError(HttpStatusCode.InternalServerError) }
        val audio = AudioApi(createHttpClient(MockEngine { gatewayCalls++; respondError(HttpStatusCode.OK) }), engines)
        assertIs<ApiResult.Failed>(audio.speak(gateway, "Hello.", null))
        assertEquals(0, gatewayCalls)
        assertNull(engines.openSpeech(gateway))
        assertTrue(engines.speechServerPicked())
    }

    @Test
    fun anotherSourcePickedLeavesTheServerAlone() = runTest {
        var serverCalls = 0
        val (engines, credentials) = engines(source = SpeechOutputSource.Hermes) { serverCalls++; respondError(HttpStatusCode.OK) }
        credentials.save(address, "sk-fixture")
        assertNull(engines.speak(gateway, "Hello."))
        assertNull(engines.openSpeech(gateway))
        assertFalse(engines.speechServerPicked())
        assertEquals(0, serverCalls)
    }

    @Test
    fun aStreamedReplyIsVoicedSentenceBySentence() = runTest {
        val asked = mutableListOf<String>()
        val (engines, credentials) = engines { request ->
            asked += Json.parseToJsonElement((request.body as TextContent).text).jsonObject["input"]!!.jsonPrimitive.content
            respond(wav(pcm, 24_000, 1), headers = headersOf(HttpHeaders.ContentType, "audio/wav"))
        }
        credentials.save(address, "")
        val stream = engines.openSpeech(gateway)!!
        stream.append("First sentence. Second")
        stream.append(" sentence.")
        stream.finish()
        val events = stream.events.toList()
        assertEquals(SpeechStreamEvent.Start(24_000, 1), events.first())
        assertIs<SpeechStreamEvent.End>(events.last())
        assertEquals(pcm.size * 2, events.filterIsInstance<SpeechStreamEvent.Audio>().sumOf { it.pcm.size })
        assertEquals(listOf("First sentence.", "Second sentence."), asked.map { it.trim() })
    }

    @Test
    fun aStreamThatFailsBeforeAnySoundFallsBack() = runTest {
        val (engines, credentials) = engines { respondError(HttpStatusCode.BadGateway) }
        credentials.save(address, "")
        val stream = engines.openSpeech(gateway)!!
        stream.append("Hello there.")
        stream.finish()
        assertEquals(listOf<SpeechStreamEvent>(SpeechStreamEvent.Fallback), stream.events.toList())
    }
}
