package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.voice.wav
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WyomingCodecTest {

    @Test
    fun anEventIsAHeaderLineThenItsDataThenItsPayload() {
        val payload = byteArrayOf(1, 2, 3, 4)
        val bytes = encodeWyomingEvent(WyomingEvent("audio-chunk", WyomingSpeech.format(16_000, 1), payload))
        val newline = bytes.indexOf('\n'.code.toByte())
        val header = parseWyomingHeader(bytes.decodeToString(0, newline))
        assertEquals("audio-chunk", header.type)
        assertEquals(4, header.payloadLength)
        val data = bytes.copyOfRange(newline + 1, newline + 1 + header.dataLength)
        val event = wyomingEventOf(header, data, bytes.copyOfRange(newline + 1 + header.dataLength, bytes.size))
        assertEquals(16_000, event.int("rate"))
        assertEquals(2, event.int("width"))
        assertEquals(1, event.int("channels"))
        assertContentEquals(payload, event.payload)
    }

    @Test
    fun dataWrittenInTheHeaderCountsTooAndTheBytesAfterItWin() {
        // Older servers put the data in the header line itself.
        val header = parseWyomingHeader("""{"type":"transcript","data":{"text":"inline","language":"en"}}""")
        assertEquals("inline", wyomingEventOf(header, null, null).text("text"))
        val merged = wyomingEventOf(header, buildJsonObject { put("text", "after") }.toString().encodeToByteArray(), null)
        assertEquals("after", merged.text("text"))
        assertEquals(JsonPrimitive("en"), merged.data["language"])
    }

    @Test
    fun anAddressIsReadAsTyped() {
        assertEquals(WyomingAddress("whisper.lan", 10300), WyomingAddress.parse("whisper.lan", 10300))
        assertEquals(WyomingAddress("192.168.1.5", 10400), WyomingAddress.parse(" 192.168.1.5:10400 ", 10300))
        assertEquals(WyomingAddress("piper.lan", 10200), WyomingAddress.parse("tcp://piper.lan:10200/", 10300))
        assertEquals(WyomingAddress("fd00::5", 10300), WyomingAddress.parse("fd00::5", 10300))
        assertEquals(WyomingAddress("fd00::5", 10301), WyomingAddress.parse("[fd00::5]:10301", 10300))
        assertEquals("[fd00::5]:10301", WyomingAddress("fd00::5", 10301).toString())
        assertNull(WyomingAddress.parse("  ", 10300))
        assertNull(WyomingAddress.parse("host:notaport", 10300))
        assertNull(WyomingAddress.parse("host:70000", 10300))
    }

    @Test
    fun leftBlankTheServerIsTheGatewaysHostOnTheDefaultPort() {
        val gateway = GatewayUrl.parse("https://hermes.example.test:8443/prefix")
        assertEquals(WyomingAddress("hermes.example.test", 10300), WyomingAddress.resolve("", gateway, 10300))
        assertEquals(WyomingAddress("other.test", 10200), WyomingAddress.resolve("other.test", gateway, 10200))
        assertNull(WyomingAddress.resolve("", null, 10300))
    }

    @Test
    fun aWavRecordingGivesItsPcmBack() {
        val pcm = ByteArray(3200) { (it % 7).toByte() }
        val read = SpeechPcm.fromWav(wav(pcm, 16_000))!!
        assertEquals(16_000, read.sampleRate)
        assertEquals(1, read.channels)
        assertContentEquals(pcm, read.bytes)
        assertEquals(100, read.durationMs)
        // Not a WAV, or not 16-bit PCM: only the gateway can read it.
        assertNull(SpeechPcm.fromWav("OggS-not-a-wav".encodeToByteArray()))
        val float = wav(pcm, 16_000).also { it[20] = 3 } // format 3: IEEE float
        assertNull(SpeechPcm.fromWav(float))
    }

    @Test
    fun stereoAtAnotherRateBecomesMonoAtSixteenKilohertz() {
        // 48 kHz stereo, left at 1000 and right at 3000: mono is their average, a third as many frames.
        val frames = 4800
        val stereo = ByteArray(frames * 4)
        for (i in 0 until frames) {
            stereo[4 * i] = (1000 and 0xFF).toByte(); stereo[4 * i + 1] = (1000 shr 8).toByte()
            stereo[4 * i + 2] = (3000 and 0xFF).toByte(); stereo[4 * i + 3] = (3000 shr 8).toByte()
        }
        val mono = SpeechPcm(stereo, 48_000, 2).monoAt(16_000)
        assertEquals(1, mono.channels)
        assertEquals(16_000, mono.sampleRate)
        assertEquals(1600 * 2, mono.bytes.size)
        val first = (mono.bytes[0].toInt() and 0xFF) or (mono.bytes[1].toInt() shl 8)
        assertEquals(2000, first)
        assertEquals(2000 / 32768f, mono.floats()[10])
    }

    @Test
    fun theDictationLanguageIsWhispersCode() {
        assertEquals("en", SpeechEngines.whisperLanguage(dev.hermeskotlin.core.settings.AppSettings(dictationLanguage = "en-US")))
        assertEquals("pt", SpeechEngines.whisperLanguage(dev.hermeskotlin.core.settings.AppSettings(dictationLanguage = "pt_BR")))
        assertNull(SpeechEngines.whisperLanguage(dev.hermeskotlin.core.settings.AppSettings(dictationLanguage = null)))
    }
}
