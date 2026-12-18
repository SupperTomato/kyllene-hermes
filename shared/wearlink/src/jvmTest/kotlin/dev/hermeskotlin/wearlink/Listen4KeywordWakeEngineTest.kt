package dev.hermeskotlin.wearlink

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Listen4KeywordWakeEngineTest {
    private class Mic(private val failAt: Int = -1, private val wait: Long = 2) : Listen4AudioSource {
        var opened = 0
        var closed = 0
        var reads = 0
        var refuse = false

        override fun open(): Listen4AudioInput? {
            if (refuse) return null
            opened++
            return object : Listen4AudioInput {
                override fun read(buffer: ShortArray): Int {
                    Thread.sleep(wait)
                    if (reads++ == failAt) return -1
                    buffer.fill(16_384)
                    return buffer.size
                }

                override fun close() {
                    closed++
                }
            }
        }
    }

    private class Model(private val ready: Boolean = true, private val hitOn: Int = -1, private val spells: Boolean = true) : Listen4KeywordModel {
        var opened: List<String>? = null
        var sensitivity: Listen4KeywordSensitivity? = null
        var closed = 0
        var fed = 0
        var lastSample = 0f

        override fun ready() = ready

        override fun open(phrases: List<String>, sensitivity: Listen4KeywordSensitivity): Listen4KeywordStream? {
            if (!spells) return null
            opened = phrases
            this.sensitivity = sensitivity
            return object : Listen4KeywordStream {
                override fun accept(samples: FloatArray, count: Int): String? {
                    lastSample = samples[0]
                    return if (++fed == hitOn) phrases.last() else null
                }

                override fun close() {
                    closed++
                }
            }
        }
    }

    @Test
    fun aPhraseHeardEndsTheListenAndGivesTheMicrophoneBack(): Unit = runBlocking {
        val mic = Mic()
        val model = Model(hitOn = 3)
        var tapped = 0
        val engine = Listen4KeywordWakeEngine(model, mic, { Listen4KeywordSensitivity.Strict }, onAudio = { _, n -> tapped += n }, io = Dispatchers.IO)
        val heard = engine.listen(listOf("hermes", "resume hermes"), 5_000)
        assertEquals(Listen4WakeHeard(Listen4WakeResult.Heard, "resume hermes"), heard)
        assertEquals(listOf("hermes", "resume hermes"), model.opened)
        assertEquals(Listen4KeywordSensitivity.Strict, model.sensitivity)
        assertEquals(0.5f, model.lastSample)
        assertEquals(3 * Listen4KeywordWakeEngine.CHUNK, tapped)
        assertEquals(1, mic.closed)
        assertEquals(1, model.closed)
    }

    @Test
    fun theWindowPassingIsNotHeard(): Unit = runBlocking {
        val mic = Mic()
        val model = Model()
        val heard = Listen4KeywordWakeEngine(model, mic, io = Dispatchers.IO).listen(listOf("hermes"), 150)
        assertEquals(Listen4WakeResult.NotHeard, heard.result)
        assertEquals(1, mic.closed)
        assertEquals(1, model.closed)
    }

    @Test
    fun withoutAModelOrASpellablePhraseItIsUnavailableAndOpensNoMicrophone(): Unit = runBlocking {
        val mic = Mic()
        assertEquals(Listen4WakeResult.Unavailable, Listen4KeywordWakeEngine(Model(ready = false), mic).listen(listOf("hermes"), 1_000).result)
        assertEquals(Listen4WakeResult.Unavailable, Listen4KeywordWakeEngine(Model(spells = false), mic).listen(listOf("\u8d6b"), 1_000).result)
        assertEquals(Listen4WakeResult.NotHeard, Listen4KeywordWakeEngine(Model(), mic).listen(emptyList(), 1_000).result)
        assertEquals(0, mic.opened)
    }

    @Test
    fun aMicrophoneThatWontOpenOrStopsIsAFailure(): Unit = runBlocking {
        val refusing = Mic().apply { refuse = true }
        val model = Model()
        assertEquals(Listen4WakeResult.Failed, Listen4KeywordWakeEngine(model, refusing).listen(listOf("hermes"), 1_000).result)
        assertEquals(1, model.closed)
        val breaking = Mic(failAt = 2)
        assertEquals(Listen4WakeResult.Failed, Listen4KeywordWakeEngine(Model(), breaking, io = Dispatchers.IO).listen(listOf("hermes"), 5_000).result)
        assertEquals(1, breaking.closed)
    }

    @Test
    fun cancellingTheListenLetsTheMicrophoneGo(): Unit = runBlocking {
        val mic = Mic()
        val model = Model()
        val listen = async { Listen4KeywordWakeEngine(model, mic, io = Dispatchers.IO).listen(listOf("hermes"), 60_000) }
        delay(100)
        listen.cancel()
        runCatching { listen.await() }
        assertEquals(1, mic.closed)
        assertEquals(1, model.closed)
        assertTrue(mic.reads > 0)
    }
}
