package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.DeviceDictationUnavailable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WakePhraseTest {
    private val phrases = WakePhrases.parse(WakePhrases.DEFAULT)

    @Test
    fun phrasesAreSplitOnCommasInAnyScript() {
        assertEquals(listOf("Hermes", "赫尔墨斯"), phrases)
        assertEquals(listOf("Hey Hermes", "Computer"), WakePhrases.parse(" Hey Hermes ，Computer, , hey hermes,"))
        assertEquals(emptyList(), WakePhrases.parse(" , ;"))
    }

    @Test
    fun aPhraseCountsAtTheStartWithOrWithoutAGreeting() {
        assertTrue(WakePhrases.heard("Hermes", phrases))
        assertTrue(WakePhrases.heard("hey Hermes what's the weather", phrases))
        assertTrue(WakePhrases.heard("OK, Hermès!", phrases))
        // A recognizer that splits the name still counts.
        assertTrue(WakePhrases.heard("her mes", phrases))
        assertTrue(WakePhrases.heard("嘿，赫尔墨斯", phrases))
    }

    @Test
    fun aPhraseSaidInPassingDoesNot() {
        assertFalse(WakePhrases.heard("I was reading about the Greek god Hermes", phrases))
        assertFalse(WakePhrases.heard("hello there", phrases))
        assertFalse(WakePhrases.heard("", phrases))
        assertFalse(WakePhrases.heard("Hermes", emptyList()))
    }

    /** A recognizer that says [words] as partial results, then waits until finished or cancelled. */
    private class FakeRecognizer(private val words: List<String> = emptyList(), private val fail: Exception? = null) : DeviceDictation {
        var listens = 0
        var finished = 0
        var language: String? = null
        private var stop = CompletableDeferred<Unit>()

        override fun available() = true

        override suspend fun listen(language: String?, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): String {
            listens++
            this.language = language
            stop = CompletableDeferred()
            fail?.let { throw it }
            words.forEach(onPartial)
            stop.await()
            return words.lastOrNull().orEmpty()
        }

        override fun finish() {
            finished++
            stop.complete(Unit)
        }
    }

    @Test
    fun aPhraseHeardMidListenEndsItAtOnce() = runTest {
        val recognizer = FakeRecognizer(listOf("hey", "hey Hermes"))
        val result = WakePhraseListener(recognizer).listen(phrases, "zh-CN", windowMs = 8_000)
        assertEquals(WakeListen.Heard, result)
        assertEquals(1, recognizer.finished)
        // The dictation language picked in Settings.
        assertEquals("zh-CN", recognizer.language)
    }

    @Test
    fun theWindowEndsAListenThatHeardNothing() = runTest {
        val recognizer = FakeRecognizer(listOf("what time is it"))
        val result = async { WakePhraseListener(recognizer).listen(phrases, null, windowMs = 8_000) }
        advanceTimeBy(8_001)
        assertEquals(WakeListen.NotHeard, result.await())
    }

    @Test
    fun aListenLetsGoWhenTheMicrophoneIsClaimed() = runTest {
        val recognizer = FakeRecognizer()
        val result = async { WakePhraseListener(recognizer).listen(phrases, null, windowMs = 60_000) }
        runCurrent()
        WakePhraseMic.claim()
        runCurrent()
        assertEquals(WakeListen.Yielded, result.await())
    }

    @Test
    fun aListenLetsGoWhenSomethingElseIsBusy() = runTest {
        var busy = false
        val result = async { WakePhraseListener(FakeRecognizer()).listen(phrases, null, windowMs = 60_000, busy = { busy }) }
        runCurrent()
        busy = true
        advanceTimeBy(WakePhraseListener.CHECK_MS + 1)
        assertEquals(WakeListen.Yielded, result.await())
        // Busy before it starts: it doesn't.
        assertEquals(WakeListen.Yielded, WakePhraseListener(FakeRecognizer()).listen(phrases, null, 1_000, busy = { true }))
    }

    @Test
    fun noRecognizerStopsTheStandby() = runTest {
        val recognizer = FakeRecognizer(fail = DeviceDictationUnavailable())
        val result = WakePhraseListener(recognizer).watch(phrases, null, keepOn = { true }, busy = { false }, onHeard = {})
        assertEquals(WakeListen.Unavailable, result)
        assertEquals(1, recognizer.listens)
    }

    @Test
    fun theStandbyStartsTheActionForEachPhraseAndGoesOn() = runTest {
        val recognizer = FakeRecognizer(listOf("Hermes"))
        var heard = 0
        val watching = async {
            WakePhraseListener(recognizer).watch(phrases, null, keepOn = { heard < 2 }, busy = { false }, onHeard = { heard++ })
        }
        advanceTimeBy(WakePhraseListener.HEARD_COOLDOWN_MS * 3)
        watching.await()
        assertEquals(2, heard)
        assertEquals(2, recognizer.listens)
    }

    @Test
    fun aFailingRecognizerRestsLongerEachTime() = runTest {
        val recognizer = FakeRecognizer(fail = IllegalStateException("busy"))
        val watching = async {
            WakePhraseListener(recognizer).watch(phrases, null, keepOn = { recognizer.listens < 4 }, busy = { false }, onHeard = {})
        }
        // 2 s, then 4 s, then 8 s between tries.
        advanceTimeBy(2_000 + 4_000 + 1)
        assertEquals(3, recognizer.listens)
        advanceTimeBy(8_000)
        watching.await()
        assertEquals(4, recognizer.listens)
    }
}
