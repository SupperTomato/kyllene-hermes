package dev.hermeskotlin.android.car4

import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.PhoneVoiceClips
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.core.voice.engines.KokoroVoice
import dev.hermeskotlin.core.voice.engines.OnDeviceSpeechUnsupported
import dev.hermeskotlin.core.voice.engines.SpeechEngines
import dev.hermeskotlin.core.wear.PhoneReplyOutput
import dev.hermeskotlin.wearlink.WatchScope
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The car's replies with This phone picked and Kokoro not downloaded yet (voicefix4): the phone's own voice reads them
 * through Android Auto, as clips, never the gateway's. Hermes's voice picked stays as it was. All invented.
 */
class Voicefix4CarSpeakerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gatewaySpeaks = AtomicInteger()

    @After
    fun tearDown() = scope.cancel()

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

    private class Clips : PhoneVoiceClips {
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        override suspend fun clip(text: String): SpokenAudio {
            asked += text
            return SpokenAudio(ByteArray(64), "audio/wav")
        }
    }

    private class Phone : PhoneReplyOutput {
        val played = java.util.Collections.synchronizedList(mutableListOf<String>())
        override fun earphones() = false
        override fun free() = true
        override suspend fun play(earphonesOnly: Boolean, next: suspend (index: Int) -> SpokenAudio?): Boolean {
            var index = 0
            while (true) played += (next(index++) ?: break).mimeType
            return true
        }
    }

    private fun audio(source: SpeechOutputSource): AudioApi {
        val engines = SpeechEngines(prefs = { AppSettings(speechOutputSource = source) }, phoneKokoro = { NotDownloaded() }, phoneLanguages = { t -> t.map { null } })
        return AudioApi(createHttpClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/api/audio/speak")) gatewaySpeaks.incrementAndGet()
            respond("""{"data_url":"data:audio/mpeg;base64,AQID","mime_type":"audio/mpeg"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }), engines)
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(10) }

    @Test
    fun thisPhoneWithoutKokoroReadsTheCarsReplyInThePhonesOwnVoice(): Unit = runBlocking {
        val clips = Clips()
        val phone = Phone()
        val speaker = PhoneCar4Speaker(audio(SpeechOutputSource.OnPhone), phone, scope, clips)
        speaker.speak(WatchScope("https://gateway.fixture.example"), "Bonjour, la construction est verte.")
        until { !speaker.speaking.value && phone.played.isNotEmpty() }
        assertEquals(listOf("audio/wav"), phone.played.toList())
        assertEquals(listOf("Bonjour, la construction est verte."), clips.asked.toList())
        assertEquals(0, gatewaySpeaks.get())
    }

    @Test
    fun hermessVoicePickedStaysTheGateways(): Unit = runBlocking {
        val clips = Clips()
        val phone = Phone()
        val speaker = PhoneCar4Speaker(audio(SpeechOutputSource.Hermes), phone, scope, clips)
        speaker.speak(WatchScope("https://gateway.fixture.example"), "The build is green.")
        until { !speaker.speaking.value && phone.played.isNotEmpty() }
        assertEquals(listOf("audio/mpeg"), phone.played.toList())
        assertTrue(clips.asked.isEmpty())
        assertEquals(1, gatewaySpeaks.get())
    }
}
