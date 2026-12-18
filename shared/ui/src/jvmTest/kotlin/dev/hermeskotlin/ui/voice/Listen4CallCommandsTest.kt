package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.wearlink.Listen4CallPhrases
import dev.hermeskotlin.wearlink.Listen4KeywordModel
import dev.hermeskotlin.wearlink.Listen4KeywordSensitivity
import dev.hermeskotlin.wearlink.Listen4KeywordStream
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Listen4CallCommandsTest {
    private class Recorder : VoiceRecorder {
        @Volatile var finished = 0

        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording = error("unused")

        override fun finish() {
            finished++
        }
    }

    /** Hears a command in audio whose first sample is its marker. */
    private class Model(private val ready: Boolean = true) : Listen4KeywordModel {
        var opened = 0
        var closed = 0

        override fun ready() = ready

        override fun open(phrases: List<String>, sensitivity: Listen4KeywordSensitivity): Listen4KeywordStream {
            opened++
            assertEquals(Listen4CallPhrases.all, phrases)
            return object : Listen4KeywordStream {
                override fun accept(samples: FloatArray, count: Int): String? = when ((samples[0] * 32_768).toInt()) {
                    SEND -> Listen4CallPhrases.SEND_NOW
                    HOLD -> Listen4CallPhrases.HOLD_ON
                    else -> null
                }

                override fun close() {
                    closed++
                }
            }
        }
    }

    private fun audio(marker: Int) = byteArrayOf(marker.toByte(), (marker shr 8).toByte(), 0, 0)

    private fun waitFor(check: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!check() && System.currentTimeMillis() < until) Thread.sleep(5)
    }

    @Test
    fun offItOnlyListens(): Unit = runBlocking {
        val model = Model()
        val commands = Listen4CallCommands { model }
        var fed = 0
        val heard = commands.around(on = false, held = false, recorder = Recorder()) {
            commands.tap { fed++ }(audio(SEND))
            Heard.Words("add eggs send now")
        }
        assertEquals(Heard.Words("add eggs send now"), heard)
        assertEquals(1, fed)
        assertEquals(0, model.opened)
        // Push to talk sends with its button.
        commands.around(on = true, held = true, recorder = Recorder()) { Heard.Silence }
        assertEquals(0, model.opened)
        // No model downloaded: as before.
        assertEquals(Heard.Silence, Listen4CallCommands { Model(ready = false) }.around(true, false, Recorder()) { Heard.Silence })
    }

    @Test
    fun sendNowEndsTheRecordingAndIsLeftOutOfTheTurn(): Unit = runBlocking {
        val model = Model()
        val recorder = Recorder()
        val commands = Listen4CallCommands { model }
        var listens = 0
        var fed = 0
        val heard = commands.around(on = true, held = false, recorder = recorder) {
            listens++
            val tap = commands.tap { fed++ }
            tap(audio(1))
            tap(audio(SEND))
            waitFor { recorder.finished > 0 }
            Heard.Words("Add eggs to my list, send now.")
        }
        assertEquals(Heard.Words("Add eggs to my list"), heard)
        assertEquals(1, listens)
        assertEquals(2, fed)
        assertEquals(1, recorder.finished)
        assertEquals(1, model.closed)
    }

    @Test
    fun holdOnAtTheEndListensAgainAndJoinsBothParts(): Unit = runBlocking {
        val model = Model()
        val commands = Listen4CallCommands { model }
        val parts = ArrayDeque(listOf<Pair<Int, Heard>>(HOLD to Heard.Words("Tell the team the meeting moved, hold on"), 1 to Heard.Words("to Thursday at ten")))
        val heard = commands.around(on = true, held = false, recorder = Recorder()) {
            val (marker, words) = parts.removeFirst()
            commands.tap {}(audio(marker))
            words
        }
        assertEquals(Heard.Words("Tell the team the meeting moved to Thursday at ten"), heard)
        assertTrue(parts.isEmpty())
        assertEquals(2, model.opened)
        assertEquals(2, model.closed)
    }

    @Test
    fun holdOnSaidMidSentenceAndTalkedPastIsJustWords(): Unit = runBlocking {
        val commands = Listen4CallCommands { Model() }
        var listens = 0
        val heard = commands.around(on = true, held = false, recorder = Recorder()) {
            listens++
            commands.tap {}(audio(HOLD))
            Heard.Words("hold on to the rail please")
        }
        assertEquals(Heard.Words("hold on to the rail please"), heard)
        assertEquals(1, listens)
    }

    @Test
    fun aHeldTurnNobodyCarriesOnIsSentAsItWas(): Unit = runBlocking {
        val commands = Listen4CallCommands { Model() }
        val parts = ArrayDeque(listOf<Heard>(Heard.Words("let me think, hold on"), Heard.Silence))
        val heard = commands.around(on = true, held = false, recorder = Recorder()) {
            commands.tap {}(audio(HOLD))
            parts.removeFirst()
        }
        assertEquals(Heard.Words("let me think"), heard)
    }

    @Test
    fun onlyACommandSaidSendsNothingAndMuteDropsAll(): Unit = runBlocking {
        val commands = Listen4CallCommands { Model() }
        val recorder = Recorder()
        assertEquals(Heard.Silence, commands.around(true, false, recorder) {
            commands.tap {}(audio(SEND))
            waitFor { recorder.finished > 0 }
            Heard.Words("Send now.")
        })
        val parts = ArrayDeque(listOf<Heard?>(Heard.Words("first, hold on"), null))
        assertNull(commands.around(true, false, Recorder()) {
            commands.tap {}(audio(HOLD))
            parts.removeFirst()
        })
    }

    @Test
    fun aHoldGoesOnAtMostAFewTimes(): Unit = runBlocking {
        val commands = Listen4CallCommands { Model() }
        var listens = 0
        val heard = commands.around(true, false, Recorder()) {
            listens++
            commands.tap {}(audio(HOLD))
            Heard.Words("part $listens hold on")
        }
        assertEquals(Listen4CallCommands.MAX_HOLDS + 1, listens)
        assertEquals(Heard.Words((1..listens).joinToString(" ") { "part $it" }), heard)
    }

    @Test
    fun commandWordsComeOffOnlyAtTheEnd() {
        val both = setOf(Listen4CallPhrases.SEND_NOW, Listen4CallPhrases.HOLD_ON)
        assertEquals("add milk", listen4WithoutCommands("add milk, hold on, send now", both))
        assertEquals("send now the report", listen4WithoutCommands("send now the report", both))
        assertEquals("add milk send now", listen4WithoutCommands("add milk send now", setOf(Listen4CallPhrases.HOLD_ON)))
        assertEquals("Hold", listen4WithoutCommands("Hold. Hold on!", both))
        assertTrue(listen4HoldsAtEnd("wait, hold on."))
        assertTrue(listen4HoldsAtEnd("and then I"))
        assertFalse(listen4HoldsAtEnd("hold on to the rail"))
    }

    private companion object {
        const val SEND = 1_000
        const val HOLD = 2_000
    }
}
