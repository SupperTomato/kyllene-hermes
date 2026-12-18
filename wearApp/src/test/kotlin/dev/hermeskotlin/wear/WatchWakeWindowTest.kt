package dev.hermeskotlin.wear

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** One wake window on the watch (talkwatch4, upstream PR #661), with a stand-in for the recognizer. */
class WatchWakeWindowTest {
    private class Engine(var available: Boolean = true, val answers: MutableList<WakeHeard> = mutableListOf()) : WatchWakeEngine {
        var listens = 0
        override fun available() = available
        override suspend fun listen(phrases: List<String>, windowMs: Long): WakeHeard {
            listens++
            kotlinx.coroutines.delay(500)
            return answers.removeFirstOrNull() ?: WakeHeard.NotHeard
        }
    }

    private fun TestScope.window(engine: Engine, granted: Boolean = true, claims: MutableList<Boolean> = mutableListOf()) =
        WatchWakeWindow(engine, claim = { background -> claims += background; granted }, now = { currentTime })

    @Test
    fun heardAndGrantedItStartsWhatTheMicButtonDoesOnce() = runTest {
        val engine = Engine(answers = mutableListOf(WakeHeard.Heard))
        val claims = mutableListOf<Boolean>()
        var started = 0
        val outcome = window(engine, claims = claims).run(listOf("Hermes"), background = false, ready = { true }, start = { started++ })
        assertEquals(WakeOutcome.Started, outcome)
        assertEquals(1, started)
        assertEquals(listOf(false), claims)
    }

    @Test
    fun refusedByThePhoneNothingStarts() = runTest {
        var started = 0
        val outcome = window(Engine(answers = mutableListOf(WakeHeard.Heard)), granted = false).run(listOf("Hermes"), true, { true }, { started++ })
        assertEquals(WakeOutcome.Refused, outcome)
        assertEquals(0, started)
    }

    @Test
    fun noPhrasesNoOnDeviceRecognizerOrABusyWatchNeverListen() = runTest {
        val engine = Engine()
        assertEquals(WakeOutcome.Skipped, window(engine).run(emptyList(), false, { true }, {}))
        assertEquals(WakeOutcome.Skipped, window(engine).run(listOf("Hermes"), false, { false }, {}))
        engine.available = false
        assertEquals(WakeOutcome.Skipped, window(engine).run(listOf("Hermes"), false, { true }, {}))
        assertEquals(0, engine.listens)
    }

    @Test
    fun itListensAgainForWhatIsLeftOfTheWindowAndThenLetsGo() = runTest {
        val engine = Engine()
        val outcome = window(engine).run(listOf("Hermes"), false, { true }, {})
        assertEquals(WakeOutcome.NotHeard, outcome)
        assertTrue(engine.listens in 2..10, "listens ${engine.listens}")
        assertTrue(currentTime <= WatchWakeWindow.WINDOW_MS + 1_000)
    }
}
