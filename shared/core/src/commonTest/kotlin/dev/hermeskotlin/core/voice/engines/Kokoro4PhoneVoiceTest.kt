package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpeechStream
import dev.hermeskotlin.core.voice.SpeechStreams
import dev.hermeskotlin.core.voice.SpokenAudio
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Kokoro on this phone voices replies, offline (kokoro4): the one-time switch to This phone and its marker, what Kokoro
 * reads, and that with This phone picked the gateway's text-to-speech is never asked. All invented.
 */
class Kokoro4PhoneVoiceTest {
    private class FakeKokoro(installed: Boolean = true, private val fails: Boolean = false) : KokoroVoice {
        override val state: StateFlow<KokoroState> = MutableStateFlow(if (installed) KokoroState.Installed else KokoroState.NotInstalled)
        val asked = ArrayList<String>()

        override fun unsupported(): OnDeviceSpeechUnsupported? = null
        override fun metered() = false
        override fun freeBytes() = 0L
        override fun download() = Unit
        override fun cancel() = Unit
        override suspend fun delete() = Unit

        override suspend fun speak(phrases: List<Pair<String, String>>, player: SpeechPlayer, speed: Float, speakerFor: (String) -> Int): Boolean {
            if (fails) return false
            val pcm = Channel<ByteArray>(Channel.UNLIMITED)
            for ((text, _) in phrases) {
                asked += text
                pcm.send(byteArrayOf(1, 0, 2, 0))
            }
            pcm.close()
            player.playPcm(24_000, 1, pcm)
            return true
        }
    }

    private val gateway = GatewayUrl.parse("https://gateway.fixture.example")
    private val onPhone = AppSettings(speechOutputSource = SpeechOutputSource.OnPhone)

    /** The phone's guess: German for anything with "Guten", English otherwise. */
    private val guess: suspend (List<String>) -> List<String?> = { texts -> texts.map { if ("Guten" in it) "de" else "en" } }

    private fun engines(prefs: AppSettings, kokoro: KokoroVoice?) =
        SpeechEngines(prefs = { prefs }, phoneKokoro = { kokoro }, phoneLanguages = guess)

    @Test
    fun hermesVoiceMovesToThisPhoneOnceWhereKokoroCanBeHad() {
        val moved = kokoro4SwitchToPhone(AppSettings(), kokoroOffered = true)
        assertEquals(SpeechOutputSource.OnPhone, moved.speechOutputSource)
        assertTrue(moved.kokoro4PhoneVoiceSet)
        // Picking Hermes again afterwards sticks: the marker is set.
        val back = moved.copy(speechOutputSource = SpeechOutputSource.Hermes)
        assertEquals(back, kokoro4SwitchToPhone(back, kokoroOffered = true))
    }

    @Test
    fun aServerTheUserSetUpStaysAndNothingMovesWithoutKokoro() {
        for (kept in listOf(SpeechOutputSource.Wyoming, SpeechOutputSource.SpeechServer)) {
            val after = kokoro4SwitchToPhone(AppSettings(speechOutputSource = kept), kokoroOffered = true)
            assertEquals(kept, after.speechOutputSource)
            assertTrue(after.kokoro4PhoneVoiceSet)
        }
        // The desktop and foss: no Kokoro, no switch and no marker, so Hermes's voice stays.
        assertEquals(AppSettings(), kokoro4SwitchToPhone(AppSettings(), kokoroOffered = false))
    }

    @Test
    fun kokoroReadsEnglishAndMandarinAndLeavesOtherLanguages() = runTest {
        assertTrue(kokoro4KokoroReads("Two meetings today. 明天见。", guess))
        assertFalse(kokoro4KokoroReads("Guten Morgen, zwei Termine heute.", guess))
        assertFalse(kokoro4KokoroReads("Здравствуйте.", guess))
        // Where the phone can't guess, Latin letters count as English.
        assertTrue(kokoro4KokoroReads("Bonjour.") { texts -> texts.map { null } })
    }

    @Test
    fun thisPhoneIsPickedOnlyWhereKokoroCanBeHad() {
        assertTrue(engines(onPhone, FakeKokoro(installed = false)).phoneVoicePicked())
        // The desktop and foss: This phone means Hermes's voice, as before.
        assertFalse(engines(onPhone, null).phoneVoicePicked())
        assertFalse(engines(AppSettings(), FakeKokoro()).phoneVoicePicked())
    }

    @Test
    fun kokoroVoicesWhatItReadsAndTheGatewayIsNeverAsked() = runTest {
        var gatewayCalls = 0
        val kokoro = FakeKokoro()
        val engines = engines(onPhone, kokoro)
        val audio = AudioApi(createHttpClient(MockEngine { gatewayCalls++; respondError(HttpStatusCode.OK) }), engines)
        val spoken = audio.speak(gateway, "It's sunny.", null)
        assertIs<ApiResult.Success<SpokenAudio>>(spoken)
        assertEquals("audio/wav", spoken.value.mimeType)
        assertEquals(listOf("It's sunny."), kokoro.asked)
        assertEquals(SpeechEngineUsed.OnDevice, engines.lastOutput)
        // German: the phone's own voice says it (a failure the callers hand to it), not the gateway.
        val german = audio.speak(gateway, "Guten Morgen.", null)
        assertIs<ApiResult.Failed>(german)
        assertEquals(KOKORO4_ON_PHONE, german.errorMessage)
        assertEquals(0, gatewayCalls)
    }

    @Test
    fun withoutKokoroDownloadedOrWorkingThePhonesVoiceSpeaksNotTheGateway() = runTest {
        for (kokoro in listOf(FakeKokoro(installed = false), FakeKokoro(fails = true))) {
            var gatewayCalls = 0
            val engines = engines(onPhone, kokoro)
            val audio = AudioApi(createHttpClient(MockEngine { gatewayCalls++; respondError(HttpStatusCode.OK) }), engines)
            val result = audio.speak(gateway, "Hello.", null)
            assertIs<ApiResult.Failed>(result)
            assertEquals(KOKORO4_ON_PHONE, result.errorMessage)
            assertEquals(0, gatewayCalls)
        }
    }

    @Test
    fun noKokoroStreamMeansNoGatewayStream() = runTest {
        var opened = 0
        val gatewayStreams = object : SpeechStreams {
            override suspend fun open(url: GatewayUrl, profile: String?): SpeechStream? {
                opened++
                return null
            }
        }
        // Kokoro not downloaded: no stream at all, so the finished reply goes piece by piece to the phone.
        assertNull(SpeechEngineSpeechStreams(gatewayStreams, engines(onPhone, FakeKokoro(installed = false))).open(gateway, null))
        assertEquals(0, opened)
        // Kokoro here: its own stream.
        assertNotNull(SpeechEngineSpeechStreams(gatewayStreams, engines(onPhone, FakeKokoro())).open(gateway, null))
        assertEquals(0, opened)
        // Where there's no Kokoro at all, This phone is Hermes's voice, stream and all.
        SpeechEngineSpeechStreams(gatewayStreams, engines(onPhone, null)).open(gateway, null)
        assertEquals(1, opened)
    }

    @Test
    fun hermesStillUsesTheGatewayWhereKokoroIsHere() = runTest {
        var gatewayCalls = 0
        val audio = AudioApi(createHttpClient(MockEngine { gatewayCalls++; respondError(HttpStatusCode.InternalServerError) }), engines(AppSettings(), FakeKokoro()))
        audio.speak(gateway, "Hello.", null)
        assertEquals(1, gatewayCalls)
    }
}
