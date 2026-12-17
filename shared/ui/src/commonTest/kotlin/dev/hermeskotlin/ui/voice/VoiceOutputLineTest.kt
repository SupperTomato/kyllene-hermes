package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.PlaybackVolume
import dev.hermeskotlin.core.voice.REPLAYED_NOTE
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.SpokenLineEnd
import dev.hermeskotlin.core.voice.VoiceMood
import dev.hermeskotlin.core.voice.wav
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class VoiceOutputLineTest {
    private val gateway = GatewayUrl.parse("https://hermes.example.test")
    private var clock = 0L
    private var settings = AppSettings()

    @AfterTest
    fun quiet() = SpokenVolumeWarning.dismiss()

    private fun line(volume: PlaybackVolume? = null, onKept: () -> Unit = {}) =
        VoiceOutputLine(prefs = { settings }, volume = { volume }, onKept = onKept, now = { clock })

    /** A gateway that takes the fuller note ([takes]), or answers 404 for it, as one without the change does. */
    private fun audio(takes: Boolean): AudioApi = AudioApi(
        createHttpClient(
            MockEngine { request ->
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                if (request.url.encodedPath == "/api/audio/playback-feedback" && !takes) {
                    respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
                } else {
                    respond("""{"ok":true}""", HttpStatusCode.OK, json)
                }
            },
            PersistentCookiesStorage(InMemoryKeyValueStore()),
        ),
    )

    private fun streamed(line: VoiceOutputLine, seconds: Int, playedMs: Long, played: Boolean, text: String = "Hello there.") {
        line.startStream(24_000, 1)
        repeat(seconds) { line.pcm(ByteArray(48_000) { 1 }) }
        line.sound(true)
        clock += playedMs
        line.sound(false)
        line.end(played, text)
    }

    @Test
    fun aLineHeardWholeIsKeptForRepeatAndTellsTheAgentNothing() = runTest {
        var kept = 0
        val line = line { kept++ }
        streamed(line, seconds = 2, playedMs = 2_000, played = true)
        val again = assertNotNull(line.kept)
        assertEquals(2, again.pcm.size)
        assertEquals("Hello there.", again.text)
        assertEquals(1, kept)
        assertEquals(SpokenLineEnd.Played, line.last?.ended)
        assertEquals(2_000L, line.last?.audioMs)
        assertNull(line.noteForNextTurn(audio(takes = true), gateway, null, "s1"))
    }

    @Test
    fun aCutLineIsInterruptedEverywhereAndNotedWhereTheGatewayTakesIt() = runTest {
        val line = line()
        streamed(line, seconds = 4, playedMs = 1_000, played = false)
        val note = assertNotNull(line.noteForNextTurn(audio(takes = false), gateway, null, "s1"))
        assertTrue(note.interrupted)
        assertNull(note.playback)
        // Told once: the next turn has nothing to say.
        assertNull(line.noteForNextTurn(audio(takes = false), gateway, null, "s1"))

        val other = line()
        streamed(other, seconds = 4, playedMs = 1_000, played = false)
        val full = assertNotNull(other.noteForNextTurn(audio(takes = true), gateway, null, "s1"))
        assertTrue(full.interrupted)
        assertTrue(full.playback.orEmpty().contains("they heard about 1 of 4 s"), full.playback)
    }

    @Test
    fun aReplayIsToldOnlyWhereTheGatewayTakesTheNote() = runTest {
        val line = line()
        streamed(line, seconds = 1, playedMs = 1_000, played = true)
        line.replayed = true
        // Not interrupted, and nothing to tell an older gateway.
        assertNull(line.noteForNextTurn(audio(takes = false), gateway, null, "s1"))
        // What a gateway answered is asked once per chat's output; another one, on a newer gateway, is told.
        val newer = line()
        newer.replayed = true
        assertEquals(REPLAYED_NOTE, newer.noteForNextTurn(audio(takes = true), gateway, null, "s1")?.playback)
    }

    @Test
    fun aLineTheChatEndedInTheMiddleOfIsOfferedOnTheNextCall() = runTest {
        val ended = line()
        streamed(ended, seconds = 3, playedMs = 1_000, played = false, text = "The train leaves at nine.")
        clock += 500
        ended.chatEnded("session-7")
        val next = line()
        val note = assertNotNull(next.noteForNextTurn(audio(takes = true), gateway, null, "session-7"))
        assertTrue(note.interrupted)
        assertTrue(note.playback.orEmpty().startsWith("On the last voice call"), note.playback)
        // Taken once.
        assertNull(line().noteForNextTurn(audio(takes = true), gateway, null, "session-7"))
    }

    @Test
    fun theAgentIsToldNothingWithTheSettingOff() = runTest {
        settings = AppSettings(voicePlaybackFeedback = false)
        val line = line()
        streamed(line, seconds = 2, playedMs = 100, played = false)
        assertNull(line.noteForNextTurn(audio(takes = true), gateway, null, "s1"))
    }

    @Test
    fun aQuietWavClipIsLevelledAndKept() {
        val line = line()
        line.startClips()
        // Half a second of a tone at about -36 dBFS: speech, but quiet.
        val quiet = ByteArray(24_000)
        for (i in 0 until 12_000) {
            val v = (kotlin.math.sin(2 * kotlin.math.PI * 220 * i / 24_000) * 0.0224 * 32767).toInt()
            quiet[2 * i] = v.toByte()
            quiet[2 * i + 1] = (v shr 8).toByte()
        }
        val clip = SpokenAudio(wav(quiet, 24_000), "audio/wav")
        val out = line.clip(clip)
        assertFalse(out === clip)
        line.end(true, "Hi.")
        assertEquals(500L, line.last?.audioMs)
        assertSame(out, line.kept?.clips?.single())

        settings = AppSettings(voiceLevelQuiet = false)
        val plain = line()
        plain.startClips()
        assertSame(clip, plain.clip(clip))
    }

    @Test
    fun aLineStartingWithTheVolumeNearlyOffWarnsOnce() {
        var raised = 0
        val volume = object : PlaybackVolume {
            var level = 0.06f
            override fun spokenVolume() = level
            override fun raiseSpokenVolume() {
                raised++
                level = 0.5f
            }
        }
        val line = line(volume)
        line.startStream(24_000, 1)
        line.pcm(ByteArray(480))
        line.sound(true)
        assertSame(volume, SpokenVolumeWarning.shown.value)
        SpokenVolumeWarning.raise()
        assertEquals(1, raised)
        assertNull(SpokenVolumeWarning.shown.value)
        line.end(true, "One.")
        assertEquals(0.06f, line.last?.volume)
        // Not again in the same chat.
        volume.level = 0.01f
        line.startStream(24_000, 1)
        line.pcm(ByteArray(480))
        line.sound(true)
        assertNull(SpokenVolumeWarning.shown.value)
    }

    @Test
    fun theMoodFollowsTheSetting() {
        assertNull(line().mood("[MOOD:happy] Yes!"))
        settings = AppSettings(voiceMoodTags = true)
        assertEquals(VoiceMood.Happy, line().mood("[MOOD:happy] Yes!"))
    }

    @Test
    fun repeatIsOfferedOnlyWhileTheChainedChatWaits() {
        val waiting = VoiceChatState(phase = VoicePhase.Listening, canRepeat = true)
        assertTrue(canRepeatNow(waiting))
        assertFalse(canRepeatNow(waiting.copy(canRepeat = false)))
        assertFalse(canRepeatNow(waiting.copy(live = true)))
        assertFalse(canRepeatNow(waiting.copy(hearing = true)))
        assertFalse(canRepeatNow(waiting.copy(muted = true)))
        assertFalse(canRepeatNow(waiting.copy(phase = VoicePhase.Speaking)))
    }

    @Test
    fun repeatPlaysTheKeptLineWithTheMicrophoneShutAndGivesItBack() = runTest {
        val played = mutableListOf<Int>()
        val states = mutableListOf<VoiceChatState>()
        val chat = MutableStateFlow(VoiceChatState(phase = VoicePhase.Listening, canRepeat = true))
        val playing = MutableStateFlow(false)
        val player = object : SpeechPlayer {
            override suspend fun play(audio: SpokenAudio) = Unit
            override suspend fun playPcm(sampleRate: Int, channels: Int, chunks: ReceiveChannel<ByteArray>, onSound: (Boolean) -> Unit) {
                states += chat.value
                assertTrue(playing.value)
                for (chunk in chunks) played += chunk.size
            }
        }
        val line = KeptVoiceLine("Say it again.", 24_000, 1, listOf(ByteArray(10), ByteArray(20)), emptyList())
        launch { repeatSpokenLine(line, chat, playing, player) }
        advanceUntilIdle()
        assertEquals(listOf(10, 20), played)
        val during = states.single()
        assertTrue(during.muted)
        assertEquals(VoicePhase.Speaking, during.phase)
        assertEquals("Say it again.", during.caption)
        assertFalse(chat.value.muted)
        assertEquals(VoicePhase.Listening, chat.value.phase)
        assertFalse(playing.value)
    }
}
