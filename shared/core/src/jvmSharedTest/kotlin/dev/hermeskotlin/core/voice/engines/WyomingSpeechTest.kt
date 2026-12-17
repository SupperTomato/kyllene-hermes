package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechInputSource
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.LiveTranscriptPurpose
import dev.hermeskotlin.core.voice.LiveTranscriptions
import dev.hermeskotlin.core.voice.SpeechStreamEvent
import dev.hermeskotlin.core.voice.SpeechStreams
import dev.hermeskotlin.core.voice.wav
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** Against a Wyoming server inside the test ([FakeWyomingServer]); `runBlocking`, as the sockets work in real time. */
class WyomingSpeechTest {
    private val gateway = GatewayUrl.parse("https://hermes.example.test")
    private val pcm = ByteArray(16_000) { (it % 50).toByte() } // half a second at 16 kHz

    private fun text(value: String) = buildJsonObject { put("text", value) }

    @Test
    fun aRecordingGoesUpAsTheWyomingFlowAndItsTranscriptComesBack() = runBlocking {
        FakeWyomingServer.whisper("turn on the lights").use { server ->
            val words = WyomingSpeech(systemWyomingConnector()).transcribe(server.address, SpeechPcm(pcm, 16_000, 1), "en")
            assertEquals("turn on the lights", words)
            val types = server.received.map { it.type }
            assertEquals(listOf("transcribe", "audio-start"), types.take(2))
            assertEquals("audio-stop", types.last())
            assertEquals("en", server.received[0].text("language"))
            assertEquals(16_000, server.received[1].int("rate"))
            // Fifth-of-a-second chunks that add up to the recording.
            val chunks = server.received.filter { it.type == "audio-chunk" }
            assertEquals(3, chunks.size)
            assertContentEquals(pcm, chunks.fold(ByteArray(0)) { all, chunk -> all + chunk.payload!! })
        }
    }

    @Test
    fun liveWordsShowAsTheServerStreamsThem() = runBlocking {
        val partials = listOf(
            WyomingEvent("transcript-partial", text("turn on")),
            WyomingEvent("transcript-start"),
            WyomingEvent("transcript-chunk", text("turn on the")),
            WyomingEvent("transcript-chunk", text(" lights")),
        )
        FakeWyomingServer.whisper("Turn on the lights.", partials).use { server ->
            val seen = CopyOnWriteArrayList<String>()
            val live = WyomingSpeech(systemWyomingConnector()).live(server.address, 16_000, null, seen::add, onEnd = {}, onFailed = { error("failed") })
            repeat(4) { live.send(ByteArray(640)) }
            assertEquals("Turn on the lights.", live.finish())
            assertEquals(listOf("turn on", "turn on the", "turn on the lights"), seen.toList())
            // No language: the server's own.
            assertNull(server.received.first().text("language"))
        }
    }

    @Test
    fun theEnginesWriteDownWithTheServerPickedAndTheGatewayIsNotAsked() = runBlocking {
        FakeWyomingServer.whisper("hello").use { server ->
            var gatewayCalls = 0
            val engines = SpeechEngines({ AppSettings(speechInputSource = SpeechInputSource.Wyoming, wyomingSttAddress = server.address.toString()) })
            val api = AudioApi(gatewayClient { gatewayCalls++ }, engines)
            assertEquals(ApiResult.Success("hello"), api.transcribe(gateway, wav(pcm, 16_000), "audio/wav", null))
            assertEquals(0, gatewayCalls)
            assertEquals(SpeechEngineUsed.Wyoming, engines.lastInput)
        }
    }

    @Test
    fun aServerOutOfReachHandsOverToTheGatewayAndIsLeftAloneForAMinute() = runBlocking {
        val clock = TestTimeSource()
        var connects = 0
        val connector = WyomingConnector { address, timeout -> connects++; systemWyomingConnector().connect(address, timeout) }
        val closed = FakeWyomingServer.closedAddress()
        val engines = SpeechEngines(
            { AppSettings(speechInputSource = SpeechInputSource.Wyoming, wyomingSttAddress = closed.toString()) },
            WyomingSpeech(connector),
            clock = clock,
        )
        var gatewayCalls = 0
        val api = AudioApi(gatewayClient { gatewayCalls++ }, engines)

        assertEquals(ApiResult.Success("from the gateway"), api.transcribe(gateway, wav(pcm, 16_000), "audio/wav", null))
        assertEquals(1, connects)
        assertEquals(1, gatewayCalls)
        assertEquals(SpeechEngineUsed.Hermes, engines.lastInput)
        // Within the minute the gateway answers straight away.
        clock += 30.seconds
        api.transcribe(gateway, wav(pcm, 16_000), "audio/wav", null)
        assertEquals(1, connects)
        assertEquals(2, gatewayCalls)
        // After it, the server is tried again.
        clock += 31.seconds
        api.transcribe(gateway, wav(pcm, 16_000), "audio/wav", null)
        assertEquals(2, connects)
    }

    @Test
    fun withHermesPickedNothingButTheGatewayIsAsked() = runBlocking {
        var connects = 0
        val engines = SpeechEngines({ AppSettings() }, WyomingSpeech { _, _ -> connects++; error("not asked") })
        var gatewayCalls = 0
        val api = AudioApi(gatewayClient { gatewayCalls++ }, engines)
        api.transcribe(gateway, wav(pcm, 16_000), "audio/wav", null)
        api.speak(gateway, "Hello.", null)
        assertEquals(0, connects)
        assertEquals(2, gatewayCalls)
    }

    @Test
    fun aRecordingThatIsntWavGoesToTheGateway() = runBlocking {
        FakeWyomingServer.whisper("never").use { server ->
            val engines = SpeechEngines({ AppSettings(speechInputSource = SpeechInputSource.Wyoming, wyomingSttAddress = server.address.toString()) })
            assertNull(engines.transcribe(gateway, byteArrayOf(1, 2, 3), "audio/ogg"))
            assertEquals(0, server.connections.get())
        }
    }

    @Test
    fun piperVoicesARepliesAsWav() = runBlocking {
        FakeWyomingServer.piper().use { server ->
            val engines = SpeechEngines({ AppSettings(speechOutputSource = SpeechOutputSource.Wyoming, wyomingTtsAddress = server.address.toString(), wyomingTtsVoice = "en_US-lessac-medium") })
            var gatewayCalls = 0
            val spoken = AudioApi(gatewayClient { gatewayCalls++ }, engines).speak(gateway, "Hello there.", null)
            val audio = assertIs<ApiResult.Success<dev.hermeskotlin.core.voice.SpokenAudio>>(spoken).value
            assertEquals("audio/wav", audio.mimeType)
            val pcm = assertNotNull(SpeechPcm.fromWav(audio.bytes))
            assertEquals(22_050, pcm.sampleRate)
            assertEquals(600, pcm.bytes.size)
            assertEquals(0, gatewayCalls)
            val asked = server.received.first { it.type == "synthesize" }
            assertEquals("Hello there.", asked.text("text"))
            assertTrue("en_US-lessac-medium" in asked.data.toString())
        }
    }

    @Test
    fun aReplyStreamsThroughPiperSentenceBySentence() = runBlocking {
        FakeWyomingServer.piper(rate = 16_000).use { server ->
            val engines = SpeechEngines({ AppSettings(speechOutputSource = SpeechOutputSource.Wyoming, wyomingTtsAddress = server.address.toString()) })
            val streams = SpeechEngineSpeechStreams({ _, _ -> error("the gateway isn't asked") }, engines)
            val stream = assertNotNull(streams.open(gateway, null))
            stream.append("First sentence **here**. Second ")
            stream.append("one, with `code`.")
            stream.finish()
            val events = stream.events.toList()
            assertEquals(SpeechStreamEvent.Start(16_000, 1), events.first())
            assertEquals(SpeechStreamEvent.End, events.last())
            assertEquals(4, events.count { it is SpeechStreamEvent.Audio })
            // Markdown is gone; each sentence went as it was finished.
            assertEquals(listOf("First sentence here.", "Second one, with code."), server.received.filter { it.type == "synthesize" }.map { it.text("text") })
        }
    }

    @Test
    fun aStreamWhoseServerIsOutOfReachFallsBackBeforeAnySound() = runBlocking {
        val clock = TestTimeSource()
        val engines = SpeechEngines(
            { AppSettings(speechOutputSource = SpeechOutputSource.Wyoming, wyomingTtsAddress = FakeWyomingServer.closedAddress().toString()) },
            clock = clock,
        )
        val stream = assertNotNull(engines.openSpeech(gateway))
        stream.append("Hello there. ")
        stream.finish()
        assertEquals(listOf<SpeechStreamEvent>(SpeechStreamEvent.Fallback), stream.events.toList())
        // The gateway's stream for the next reply, for the next minute.
        val gatewayStreams = SpeechStreams { _, _ -> null }
        assertNull(SpeechEngineSpeechStreams(gatewayStreams, engines).open(gateway, null))
        assertNull(engines.openSpeech(gateway))
    }

    @Test
    fun liveTranscriptionsGoToTheServerPickedOrTheGatewaysOrNone() = runBlocking {
        var gatewayOpens = 0
        val gatewayLive = LiveTranscriptions { _, _, _, _, _, _ -> gatewayOpens++; null }
        FakeWyomingServer.whisper("hi").use { server ->
            var prefs = AppSettings(speechInputSource = SpeechInputSource.Wyoming, wyomingSttAddress = server.address.toString())
            val onDevice = FakeOnDevice(installed = true)
            val live = SpeechEngineLiveTranscriptions(gatewayLive, SpeechEngines({ prefs }, onDevice = { onDevice }))
            val wyoming = assertNotNull(live.open(gateway, null, 16_000, LiveTranscriptPurpose.Dictation, {}, {}))
            wyoming.send(ByteArray(640))
            assertEquals("hi", wyoming.finish())
            assertEquals(0, gatewayOpens)
            // A phone model writes the whole recording down once it ends: no live transcription at all.
            prefs = prefs.copy(speechInputSource = SpeechInputSource.OnDevice)
            assertNull(live.open(gateway, null, 16_000, LiveTranscriptPurpose.Dictation, {}, {}))
            assertEquals(0, gatewayOpens)
            // Until one is downloaded, the gateway's.
            onDevice.installed = false
            live.open(gateway, null, 16_000, LiveTranscriptPurpose.Dictation, {}, {})
            assertEquals(1, gatewayOpens)
        }
    }

    @Test
    fun aDownloadedModelWritesTheRecordingDown() = runBlocking {
        val onDevice = FakeOnDevice(installed = true)
        val engines = SpeechEngines({ AppSettings(speechInputSource = SpeechInputSource.OnDevice, dictationLanguage = "de-DE") }, onDevice = { onDevice })
        var gatewayCalls = 0
        val result = AudioApi(gatewayClient { gatewayCalls++ }, engines).transcribe(gateway, wav(pcm, 48_000), "audio/wav", null)
        assertEquals(ApiResult.Success("on the phone"), result)
        assertEquals(0, gatewayCalls)
        assertEquals(SpeechEngineUsed.OnDevice, engines.lastInput)
        // At the rate the models take, in the dictation language.
        assertEquals(16_000, onDevice.heard?.sampleRate)
        assertEquals("de", onDevice.language)
    }

    private fun gatewayClient(onCall: () -> Unit) = createHttpClient(MockEngine { request ->
        onCall()
        val body = if (request.url.encodedPath.endsWith("speak")) {
            """{"data_url":"data:audio/mpeg;base64,AAAA","mime_type":"audio/mpeg"}"""
        } else {
            """{"transcript":"from the gateway"}"""
        }
        respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
    })
}

/** Phone models that are only pretend, for the engines' routing. */
internal class FakeOnDevice(var installed: Boolean) : OnDeviceSpeech {
    var heard: SpeechPcm? = null
    var language: String? = null
    override val models = SpeechModelCatalogue.all
    override val states = kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String, SpeechModelState>())
    override fun unsupported(): OnDeviceSpeechUnsupported? = null
    override fun metered() = false
    override fun freeBytes() = Long.MAX_VALUE
    override fun installed(id: String) = installed
    override fun download(id: String) = Unit
    override fun cancel(id: String) = Unit
    override suspend fun delete(id: String) = Unit
    override suspend fun transcribe(id: String, pcm: SpeechPcm, language: String?): String {
        heard = pcm
        this.language = language
        return "on the phone"
    }
}
