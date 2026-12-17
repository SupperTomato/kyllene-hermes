package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.ClipPosition
import dev.hermeskotlin.core.voice.ClipTransport
import dev.hermeskotlin.core.voice.InMemoryReadAloudVoices
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ReadAloudPlaybackTest {
    private fun timeline() = ReadAloudTimeline(listOf("One. Two.", "Three. Four. Five.", "Six."))

    @Test
    fun aJumpInsideThePieceStaysInIt() {
        val t = timeline()
        assertEquals(ReadAloudTarget.InClip(3_000), t.resolve(ReadAloudJump.By(-5_000), 1, ClipPosition(8_000, 10_000)))
        assertEquals(ReadAloudTarget.InClip(9_000), t.resolve(ReadAloudJump.By(5_000), 1, ClipPosition(4_000, 10_000)))
    }

    @Test
    fun aJumpBackPastTheStartGoesIntoThePieceBefore() {
        val t = timeline()
        t.durations[0] = 6_000
        // 2 s into piece 1, back 5 s: 3 s before piece 1's start, so 3 s from the end of piece 0.
        assertEquals(ReadAloudTarget.Piece(0, 3_000), t.resolve(ReadAloudJump.By(-5_000), 1, ClipPosition(2_000, 10_000)))
        // The first piece can't go further back than its start.
        assertEquals(ReadAloudTarget.InClip(0), t.resolve(ReadAloudJump.By(-5_000), 0, ClipPosition(1_000, 6_000)))
    }

    @Test
    fun aJumpOnPastTheEndGoesToTheNextPieceOrEnds() {
        val t = timeline()
        assertEquals(ReadAloudTarget.Piece(2, 0), t.resolve(ReadAloudJump.By(5_000), 1, ClipPosition(8_000, 10_000)))
        assertEquals(ReadAloudTarget.Piece(3, 0), t.resolve(ReadAloudJump.By(5_000), 2, ClipPosition(1_000, 2_000)))
    }

    @Test
    fun withoutAPositionAJumpMovesAPiece() {
        val t = timeline()
        assertEquals(ReadAloudTarget.Piece(0, 0), t.resolve(ReadAloudJump.By(-5_000), 1, null))
        assertEquals(ReadAloudTarget.Piece(2, 0), t.resolve(ReadAloudJump.By(5_000), 1, null))
    }

    @Test
    fun theSeekBarLandsInThePieceForThatShareOfTheWhole() {
        val t = timeline()
        t.durations[0] = 4_000
        t.durations[1] = 4_000
        t.durations[2] = 2_000
        assertEquals(10_000, t.total())
        assertEquals(ReadAloudTarget.Piece(1, 1_000), t.resolve(ReadAloudJump.To(0.5f), 0, ClipPosition(100, 4_000)))
        assertEquals(ReadAloudTarget.InClip(2_000), t.resolve(ReadAloudJump.To(0.2f), 0, ClipPosition(100, 4_000)))
    }

    @Test
    fun theLineFollowsThePositionByCharacters() {
        val t = timeline()
        assertEquals(listOf("One.", "Two.", "Three.", "Four.", "Five.", "Six."), t.lines)
        t.durations[1] = 9_000
        assertEquals(2, t.lineAt(1, 0))
        assertEquals(3, t.lineAt(1, 4_000))
        assertEquals(4, t.lineAt(1, 8_900))
        // A line on from "Three.": "Four." in the same piece, a third of the way in by characters.
        assertEquals(ReadAloudTarget.InClip(3_000), t.resolve(ReadAloudJump.Line(1), 1, ClipPosition(100, 9_000)))
        assertIs<ReadAloudTarget.Piece>(t.resolve(ReadAloudJump.Line(-1), 1, ClipPosition(100, 9_000)))
    }

    @Test
    fun chineseCharactersWeighMoreThanLatinOnes() {
        assertEquals(3 * 3 + 1, ReadAloudTimeline.weight("你好吗?"))
    }

    @Test
    fun speedsCycleAndAreLabelled() {
        assertEquals(1.25f, nextReadAloudSpeed(1f))
        assertEquals(0.75f, nextReadAloudSpeed(2f))
        assertEquals(1.25f, nextReadAloudSpeed(1.1f))
        assertEquals("1×", readAloudSpeedLabel(1f))
        assertEquals("1.25×", readAloudSpeedLabel(1.25f))
        assertEquals("0.75×", readAloudSpeedLabel(0.75f))
        assertEquals("1.5×", readAloudSpeedLabel(1.5f))
        assertEquals("1:05", readAloudTime(65_000))
    }

    /** A player whose clips play until the test lets each one end, and which can say where it is and seek. */
    private class SteppedPlayer : SpeechPlayer, ClipTransport {
        val played = Channel<String>(Channel.UNLIMITED)
        val ends = Channel<Unit>(Channel.UNLIMITED)
        var startAt = mutableListOf<Long>()
        var speeds = mutableListOf<Float>()
        var position = ClipPosition(2_000, 10_000)
        var seeks = mutableListOf<Long>()
        override suspend fun play(audio: SpokenAudio) {
            played.send(audio.bytes.decodeToString())
            ends.receive()
        }
        override fun clipPosition() = position
        override fun seekClip(positionMs: Long): Boolean = seeks.add(positionMs)
        override fun startNextClipAt(positionMs: Long) {
            startAt += positionMs
        }
        override fun setClipSpeed(speed: Float): Boolean = speeds.add(speed)
    }

    @Test
    fun aJumpBackReplaysThePieceBeforeFromItsKeptTake() = runTest {
        val spoken = SharedLog()
        val player = SteppedPlayer()
        val playback = ReadAloudPlayback(
            VoiceAudioFixtures.audio("", spoken = spoken),
            player,
            InMemoryReadAloudVoices(),
            VoiceOutputLine(prefs = { AppSettings() }, volume = { null }, onKept = {}),
            MutableStateFlow(false),
        )
        val long = "First sentence of the reply is here. " + "This second part is much longer and goes on for a while. ".repeat(4)
        run {
            val reading = async {
                playback.read("k", long, VoiceAudioFixtures.gateway, null, "kept", 1.5f, onError = {}, onDevice = null)
            }
            val first = player.played.receive()
            player.ends.send(Unit)
            val second = player.played.receive()
            playback.progress.first { it.key == "k" }
            // 2 s into the second piece, back 5 s: into the first piece again.
            playback.skipBy(-5_000)
            assertEquals(first, player.played.receive())
            player.ends.send(Unit)
            assertEquals(second, player.played.receive())
            player.ends.send(Unit)
            assertTrue(reading.await())
            // The first piece was voiced once: going back played the kept take.
            assertEquals(1, spoken.all.count { it == first })
            assertEquals(listOf(1.5f, 1f), player.speeds)
        }
    }
}
