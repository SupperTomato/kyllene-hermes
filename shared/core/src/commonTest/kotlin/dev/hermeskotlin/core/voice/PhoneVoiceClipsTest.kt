package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.engines.KOKORO4_ON_PHONE
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.core.voice.engines.KokoroVoice
import dev.hermeskotlin.core.voice.engines.OnDeviceSpeechUnsupported
import dev.hermeskotlin.core.voice.engines.SpeechEngines
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What This phone's Kokoro (or a speech server that's down) can't voice, the clip-only paths get from the phone's own
 * voice (voicefix4), never from the gateway; every other result stays as it was. All invented.
 */
class PhoneVoiceClipsTest {
    /** Kokoro not downloaded yet: it voices nothing. */
    private class NotDownloaded : KokoroVoice {
        override val state: StateFlow<KokoroState> = MutableStateFlow(KokoroState.NotInstalled)
        override fun unsupported(): OnDeviceSpeechUnsupported? = null
        override fun metered() = false
        override fun freeBytes() = 0L
        override fun download() = Unit
        override fun cancel() = Unit
        override suspend fun delete() = Unit
        override suspend fun speak(phrases: List<Pair<String, String>>, player: SpeechPlayer, speed: Float, speakerFor: (String) -> Int) = false
    }

    private class Clips(private val fails: Boolean = false) : PhoneVoiceClips {
        val asked = ArrayList<String>()
        override suspend fun clip(text: String): SpokenAudio? {
            asked += text
            if (fails) error("the engine broke")
            return SpokenAudio(byteArrayOf(1, 2, 3), "audio/wav")
        }
    }

    private val gateway = GatewayUrl.parse("https://gateway.fixture.example")
    private var gatewayCalls = 0

    private fun audio(source: SpeechOutputSource, gatewayWorks: Boolean = false): AudioApi {
        val engines = SpeechEngines(prefs = { AppSettings(speechOutputSource = source) }, phoneKokoro = { NotDownloaded() }, phoneLanguages = { t -> t.map { null } })
        val client = createHttpClient(MockEngine {
            gatewayCalls++
            if (gatewayWorks) {
                respond("""{"data_url":"data:audio/mpeg;base64,AQID","mime_type":"audio/mpeg"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                respondError(HttpStatusCode.InternalServerError)
            }
        })
        return AudioApi(client, engines)
    }

    @Test
    fun thisPhoneWithKokoroNotDownloadedGetsThePhonesOwnVoiceNeverTheGateways() = runTest {
        val clips = Clips()
        val clip = audio(SpeechOutputSource.OnPhone).speakClip(gateway, "Guten Morgen.", null, clips)
        assertEquals("audio/wav", clip?.mimeType)
        assertEquals(listOf("Guten Morgen."), clips.asked)
        assertEquals(0, gatewayCalls)
    }

    @Test
    fun aSpeechServerThatsDownGetsThePhonesOwnVoiceToo() = runTest {
        val clips = Clips()
        val clip = audio(SpeechOutputSource.SpeechServer).speakClip(gateway, "The build is green.", null, clips)
        assertContentEquals(byteArrayOf(1, 2, 3), clip?.bytes)
        assertEquals(listOf("The build is green."), clips.asked)
        assertEquals(0, gatewayCalls)
    }

    @Test
    fun hermessVoiceIsUntouchedWhetherItWorksOrNot() = runTest {
        val clips = Clips()
        val made = audio(SpeechOutputSource.Hermes, gatewayWorks = true).speakClip(gateway, "Hello.", null, clips)
        assertEquals("audio/mpeg", made?.mimeType)
        // The gateway's own failure is no reason for the phone's voice: it stays silent, as before.
        assertNull(audio(SpeechOutputSource.Hermes).speakClip(gateway, "Hello.", null, clips))
        assertTrue(clips.asked.isEmpty())
        assertEquals(2, gatewayCalls)
    }

    @Test
    fun withoutAClipMakerOrWhenItFailsThereIsNoClip() = runTest {
        assertNull(audio(SpeechOutputSource.OnPhone).speakClip(gateway, "Hello.", null, clips = null))
        val broken = Clips(fails = true)
        assertNull(audio(SpeechOutputSource.OnPhone).speakClip(gateway, "Hello.", null, broken))
        assertEquals(1, broken.asked.size)
        assertEquals(0, gatewayCalls)
    }

    @Test
    fun onlyTheTwoPhoneVoiceFailuresTakeOver() {
        assertTrue(phoneVoiceTakesOver(ApiResult.Failed(503, KOKORO4_ON_PHONE)))
        assertTrue(phoneVoiceTakesOver(ApiResult.Failed(503, SPEECH_SERVER_DOWN)))
        assertFalse(phoneVoiceTakesOver(ApiResult.Failed(503, "Text-to-speech isn't set up.")))
        assertFalse(phoneVoiceTakesOver(ApiResult.Success(SpokenAudio(ByteArray(1), "audio/wav"))))
    }

    @Test
    fun theEnginesFileIsNamedByItsFirstBytes() {
        val wav = "RIFF".encodeToByteArray() + ByteArray(60)
        assertEquals("audio/wav", phoneVoiceClipType(wav))
        // A WAV no longer than its header holds no sound.
        assertNull(phoneVoiceClipType("RIFF".encodeToByteArray() + ByteArray(40)))
        assertEquals("audio/ogg", phoneVoiceClipType("OggS".encodeToByteArray() + ByteArray(8)))
        assertEquals("audio/mpeg", phoneVoiceClipType("ID3".encodeToByteArray() + ByteArray(8)))
        assertEquals("audio/mpeg", phoneVoiceClipType(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0, 0)))
        assertNull(phoneVoiceClipType(ByteArray(0)))
        assertNull(phoneVoiceClipType("<html>".encodeToByteArray()))
    }
}
