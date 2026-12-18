package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Listen4Settings
import dev.hermeskotlin.core.settings.Listen4WakeEngineChoice
import dev.hermeskotlin.core.settings.WakeListening3Settings
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.wearlink.Listen4WakeEngine
import dev.hermeskotlin.wearlink.Listen4WakeHeard
import dev.hermeskotlin.wearlink.Listen4WakeResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Listen4WakeDictationTest {
    private class Recognizer(private val says: String = "hermes", private val there: Boolean = true) : DeviceDictation {
        var listens = 0
        var finishes = 0

        override fun available() = there

        override suspend fun listen(language: String?, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): String {
            listens++
            return says
        }

        override fun finish() {
            finishes++
        }
    }

    private class Engine(private val there: Boolean = true, private val answer: Listen4WakeHeard? = null) : Listen4WakeEngine {
        var asked: List<String>? = null
        val started = CompletableDeferred<Unit>()

        override fun available() = there

        override suspend fun listen(phrases: List<String>, windowMs: Long): Listen4WakeHeard {
            asked = phrases
            started.complete(Unit)
            return answer ?: awaitCancellation()
        }
    }

    private fun settings(engine: Listen4WakeEngineChoice, resume: Boolean = false) = MutableStateFlow<AppSettings?>(
        AppSettings(
            wakePhrase = true,
            wakePhrases = "Hermes, hey luna",
            wakeListening3 = WakeListening3Settings(wakeResume = resume, wakeLearned = listOf("her mess")),
            listen4 = Listen4Settings(wakeEngine = engine),
        ),
    )

    @Test
    fun theRecognizerListensUnlessTheKeywordModelIsPicked(): Unit = runBlocking {
        val recognizer = Recognizer()
        val engine = Engine(answer = Listen4WakeHeard(Listen4WakeResult.Heard, "hermes"))
        val ears = Listen4WakeDictation(recognizer, settings(Listen4WakeEngineChoice.Recognizer)) { engine }
        assertEquals("hermes", ears.listen(null))
        assertEquals(1, recognizer.listens)
        assertEquals(null, engine.asked)
    }

    @Test
    fun theKeywordModelHearsThePhrasesAndHandsBackTheOneHeard(): Unit = runBlocking {
        val recognizer = Recognizer()
        val engine = Engine(answer = Listen4WakeHeard(Listen4WakeResult.Heard, "resume Hermes"))
        val ears = Listen4WakeDictation(recognizer, settings(Listen4WakeEngineChoice.KeywordModel, resume = true)) { engine }
        val partial = mutableListOf<String>()
        assertEquals("resume Hermes", ears.listen("en-US", onPartial = { partial += it }))
        assertEquals(listOf("resume Hermes"), partial)
        assertEquals(0, recognizer.listens)
        assertEquals(listOf("Hermes", "hey luna", "her mess", "resume Hermes", "continue Hermes"), engine.asked)
        // As the wake listen matches it: the resume phrase is told apart as before.
        assertTrue(WakePhrases.heard("resume Hermes", engine.asked!!))
        assertTrue(WakeListening3Phrases.isResume("resume Hermes", listOf("resume Hermes", "continue Hermes")))
    }

    @Test
    fun withoutAModelOrAPhraseItCanSpellTheRecognizerListens(): Unit = runBlocking {
        val missing = Recognizer()
        assertEquals("hermes", Listen4WakeDictation(missing, settings(Listen4WakeEngineChoice.KeywordModel)) { Engine(there = false) }.listen(null))
        assertEquals(1, missing.listens)
        val unspellable = Recognizer()
        val engine = Engine(answer = Listen4WakeHeard(Listen4WakeResult.Unavailable))
        assertEquals("hermes", Listen4WakeDictation(unspellable, settings(Listen4WakeEngineChoice.KeywordModel)) { engine }.listen(null))
        assertEquals(1, unspellable.listens)
        // No engine in this build at all.
        assertTrue(Listen4WakeDictation(Recognizer(), settings(Listen4WakeEngineChoice.KeywordModel)) { null }.available())
        assertFalse(Listen4WakeDictation(Recognizer(there = false), settings(Listen4WakeEngineChoice.KeywordModel)) { null }.available())
        assertTrue(Listen4WakeDictation(Recognizer(there = false), settings(Listen4WakeEngineChoice.KeywordModel)) { Engine() }.available())
    }

    @Test
    fun notHeardIsSilenceAndAFailedMicrophoneThrows(): Unit = runBlocking {
        val quiet = Listen4WakeDictation(Recognizer(), settings(Listen4WakeEngineChoice.KeywordModel)) { Engine(answer = Listen4WakeHeard(Listen4WakeResult.NotHeard)) }
        assertEquals("", quiet.listen(null))
        val broken = Listen4WakeDictation(Recognizer(), settings(Listen4WakeEngineChoice.KeywordModel)) { Engine(answer = Listen4WakeHeard(Listen4WakeResult.Failed)) }
        assertFailsWith<IllegalStateException> { broken.listen(null) }
    }

    @Test
    fun finishEndsAKeywordListenAsNothingHeard(): Unit = runBlocking {
        val recognizer = Recognizer()
        val engine = Engine()
        val ears = Listen4WakeDictation(recognizer, settings(Listen4WakeEngineChoice.KeywordModel)) { engine }
        val listen = async { ears.listen(null) }
        engine.started.await()
        ears.finish()
        assertEquals("", withTimeout(5_000) { listen.await() })
        assertEquals(1, recognizer.finishes)
    }

    @Test
    fun cancellingTheWakeListenStillCancels(): Unit = runBlocking {
        val engine = Engine()
        val ears = Listen4WakeDictation(Recognizer(), settings(Listen4WakeEngineChoice.KeywordModel)) { engine }
        val listen = async { ears.listen(null) }
        engine.started.await()
        listen.cancel()
        assertTrue(runCatching { listen.await() }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
    }
}
