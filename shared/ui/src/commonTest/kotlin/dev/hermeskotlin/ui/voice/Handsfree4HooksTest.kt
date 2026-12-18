package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Handsfree4Settings
import dev.hermeskotlin.core.voice.Handsfree4ReviewLine
import dev.hermeskotlin.core.voice.Handsfree4ReviewOutcome
import dev.hermeskotlin.core.voice.LiveFragment
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.handsfree.Handsfree4AsideJudge
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchDecision
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchGate
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchUse
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchVerdict
import dev.hermeskotlin.core.voice.handsfree.VoiceMatcher
import dev.hermeskotlin.core.voice.wav
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** handsfree4's hooks in the voice chat: each does nothing while off, and what it does when on. Invented audio and words. */
class Handsfree4HooksTest {
    private class Player : SpeechPlayer {
        var pcmPlays = 0
        override suspend fun play(audio: SpokenAudio) = Unit
        override suspend fun playPcm(sampleRate: Int, channels: Int, chunks: ReceiveChannel<ByteArray>, onSound: (Boolean) -> Unit) {
            for (chunk in chunks) Unit
            pcmPlays++
        }
    }

    private class Matcher(enrolled: Boolean) : VoiceMatcher {
        override val enrolled: StateFlow<Boolean> = MutableStateFlow(enrolled)
        override val lastDecision: StateFlow<VoiceMatchDecision?> = MutableStateFlow(null)
        override fun available() = true
        override fun check(samples: FloatArray) = VoiceMatchDecision(VoiceMatchVerdict.Accepted)
        override fun enroll(sentences: List<FloatArray>) = true
        override fun delete() = Unit
    }

    private class Gate(private val accept: Boolean) : VoiceMatchGate {
        val asked = mutableListOf<Pair<VoiceMatchUse, Int>>()
        override fun accepts(use: VoiceMatchUse, samples: FloatArray): Boolean {
            asked += use to samples.size
            return accept
        }
    }

    private val line = Recording(wav(ByteArray(16_000 * 2), 16_000), "audio/wav", heardSpeech = true)
    private fun on(change: Handsfree4Settings.() -> Handsfree4Settings) = VoiceOptions(handsfree4 = Handsfree4Settings().change())

    @Test
    fun everythingStartsOffAndReachesTheVoiceOptions() {
        val h = AppSettings().handsfree4
        assertFalse(h.ownVoiceGate || h.roomAsides || h.asideJudge || h.quietNotificationsInCall || h.backchannel || h.memoryReview)
        assertEquals(30, h.asideQuietSeconds)
        val set = Handsfree4Settings(roomAsides = true, memoryReview = true)
        assertEquals(set, voiceOptionsOf(AppSettings(handsfree4 = set)).handsfree4)
    }

    @Test
    fun aRecordingsSamplesAreReadFromItsWav() {
        val pcm = ByteArray(8) { if (it % 2 == 1) 0x40 else 0 }
        val samples = handsfree4Samples(wav(pcm, 16_000))!!
        assertEquals(4, samples.size)
        assertEquals(0.5f, samples[0])
        assertNull(handsfree4Samples(ByteArray(100)))
        assertNull(handsfree4Samples("OggS".encodeToByteArray() + ByteArray(60)))
        // Only the first seconds are checked.
        assertEquals(16_000 * 2, handsfree4Samples(wav(ByteArray(16_000 * 2 * 5), 16_000), maxSeconds = 2)!!.size)
    }

    @Test
    fun theOwnVoiceGateChecksOnlyWhenOnAndEnrolled() = runTest {
        val reject = Gate(accept = false)
        val notes = mutableListOf<String>()
        fun hooks(enrolled: Boolean) = Handsfree4Hooks(Player(), gate = { reject }, matcher = { Matcher(enrolled) }, judge = { null }, review = { _, _ -> Handsfree4ReviewOutcome.Done })
        // Off: never asked.
        assertTrue(hooks(true).ownVoice(VoiceOptions(), line, held = false) { notes += it })
        assertFalse(hooks(true).checksLine(VoiceOptions(), held = false))
        // On but nothing enrolled: everyone passes, as without it.
        assertTrue(hooks(false).ownVoice(on { copy(ownVoiceGate = true) }, line, held = false) { notes += it })
        // Push to talk and Talk aren't hands-free lines.
        assertTrue(hooks(true).ownVoice(on { copy(ownVoiceGate = true) }, line, held = true) { notes += it })
        assertTrue(reject.asked.isEmpty())
        assertTrue(notes.isEmpty())
        // On and enrolled: another voice stays on the phone, and the screen says so.
        val gated = hooks(true)
        assertTrue(gated.checksLine(on { copy(ownVoiceGate = true) }, held = false))
        assertFalse(gated.ownVoice(on { copy(ownVoiceGate = true) }, line, held = false) { notes += it })
        assertEquals(listOf(VoiceMatchUse.Line to 16_000), reject.asked)
        assertEquals(1, notes.size)
    }

    @Test
    fun aGateThatThrowsLetsTheLineThrough() = runTest {
        val broken = VoiceMatchGate { _, _ -> error("model gone") }
        val hooks = Handsfree4Hooks(Player(), gate = { broken }, matcher = { Matcher(true) }, judge = { null }, review = { _, _ -> Handsfree4ReviewOutcome.Done })
        assertTrue(hooks.ownVoice(on { copy(ownVoiceGate = true) }, line, held = false) {})
    }

    @Test
    fun roomAsidesHoldBackALineAfterQuietUntilTheName() = runTest {
        var clock = 0L
        var judged = 0
        val judge = Handsfree4AsideJudge { _, _, _ ->
            judged++
            buildJsonObject { put("text", "ROOM") }
        }
        val notes = mutableListOf<String>()
        val hooks = Handsfree4Hooks(Player(), gate = { null }, matcher = { null }, judge = { judge }, review = { _, _ -> Handsfree4ReviewOutcome.Done }, now = { clock })
        // Off, or pressed for: every line goes, and nothing is asked.
        assertEquals("pass the salt", hooks.admit("pass the salt", VoiceOptions(), pressed = false) { notes += it })
        assertEquals("pass the salt", hooks.admit("pass the salt", on { copy(roomAsides = true, asideJudge = true) }, pressed = true) { notes += it })
        assertEquals(0, judged)
        // On, after a quiet spell: held, and said.
        clock = 40_000
        assertNull(hooks.admit("pass the salt", on { copy(roomAsides = true) }, pressed = false) { notes += it })
        assertEquals(1, notes.size)
        // The name alone within 10 s sends the held line.
        clock = 45_000
        assertEquals("pass the salt", hooks.admit("Hermes", on { copy(roomAsides = true) }, pressed = false) { notes += it })
        // With the quick check on, a line without the name is put to it; a named one isn't.
        assertNull(hooks.admit("did you lock the car", on { copy(roomAsides = true, asideJudge = true) }, pressed = false) { notes += it })
        assertEquals(1, judged)
        assertEquals("Hermes, what's on tonight", hooks.admit("Hermes, what's on tonight", on { copy(roomAsides = true, asideJudge = true) }, pressed = false) { notes += it })
        assertEquals(1, judged)
    }

    @Test
    fun theMmHmPlaysOnlyWhenOnAndInAPause() = runTest {
        var clock = 0L
        val player = Player()
        val hooks = Handsfree4Hooks(player, gate = { null }, matcher = { null }, judge = { null }, review = { _, _ -> Handsfree4ReviewOutcome.Done }, now = { clock })
        assertNull(hooks.mmHm(this, VoiceOptions(), VoiceActivity(), held = false))
        assertNull(hooks.mmHm(this, on { copy(backchannel = true) }, VoiceActivity(), held = true))
        val mmHm = assertNotNull(hooks.mmHm(this, on { copy(backchannel = true) }, VoiceActivity(), held = false))
        fun feed(ms: Long, level: Float) {
            repeat((ms / 20).toInt()) {
                clock += 20
                mmHm.level(level)
            }
        }
        feed(100, 0.005f)
        feed(7_000, 0.2f)
        feed(400, 0.005f)
        runCurrent()
        assertEquals(1, player.pcmPlays)
        assertEquals("so then we drove home", mmHm.clean("so then mm-hmm we drove home"))
    }

    @Test
    fun theMemoryReviewRunsOnlyWhenOnAndSomethingWasSaid() = runTest {
        val reviews = mutableListOf<Pair<String?, List<Handsfree4ReviewLine>>>()
        val hooks = Handsfree4Hooks(Player(), gate = { null }, matcher = { null }, judge = { null }, review = { profile, lines ->
            reviews += profile to lines
            Handsfree4ReviewOutcome.Done
        })
        val spoken = listOf(
            LiveFragment(LiveFragment.Speaker.User, "My train is at seven tomorrow", 0, 1),
            LiveFragment(LiveFragment.Speaker.Assistant, "Got it.", 1, 2),
        )
        hooks.liveCallEnded(this, "kitchen", spoken, VoiceOptions())
        runCurrent()
        assertTrue(reviews.isEmpty())
        hooks.liveCallEnded(this, "kitchen", listOf(spoken[1]), on { copy(memoryReview = true) })
        runCurrent()
        assertTrue(reviews.isEmpty())
        hooks.liveCallEnded(this, "kitchen", spoken, on { copy(memoryReview = true) })
        runCurrent()
        val expected: List<Pair<String?, List<Handsfree4ReviewLine>>> =
            listOf("kitchen" to listOf(Handsfree4ReviewLine(true, "My train is at seven tomorrow"), Handsfree4ReviewLine(false, "Got it.")))
        assertEquals(expected, reviews)
        // A chained chat that never started has nothing to review.
        hooks.chatEnded(this, on { copy(memoryReview = true) })
        runCurrent()
        assertEquals(1, reviews.size)
    }

    private val failing: suspend (String?, List<Handsfree4ReviewLine>) -> Handsfree4ReviewOutcome = { _, _ -> error("offline") }

    @Test
    fun aReviewThatFailsIsSwallowed() = runTest {
        val hooks = Handsfree4Hooks(Player(), gate = { null }, matcher = { null }, judge = { null }, review = failing)
        hooks.liveCallEnded(this, null, listOf(LiveFragment(LiveFragment.Speaker.User, "I prefer window seats on trains", 0, 1)), on { copy(memoryReview = true) })
        runCurrent()
    }
}
