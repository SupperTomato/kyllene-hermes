package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Dictation's vocabulary: names put right before sending, learned and written that way later. */
class DictationVocabularyTest {

    @Test
    fun aNamePutRightIsFoundAndARewriteIsnt() {
        assertEquals(
            listOf(LearnedWord("cube flow", "Kubeflow")),
            dictationCorrections("Deploy it with cube flow today", "Deploy it with Kubeflow today"),
        )
        assertEquals(
            listOf(LearnedWord("her mess", "Hermes")),
            dictationCorrections("ask her mess about the logs", "ask Hermes about the logs"),
        )
        // The same word, given a capital mid-sentence: a name.
        assertEquals(listOf(LearnedWord("magpie", "Magpie")), dictationCorrections("open the magpie page", "open the Magpie page"))
        // A capital that only starts the sentence, a different word altogether, a longer rewrite: nothing learned.
        assertEquals(emptyList(), dictationCorrections("deploy it now", "Deploy it now"))
        assertEquals(emptyList(), dictationCorrections("send it to the team", "send it to Anna"))
        assertEquals(emptyList(), dictationCorrections("check the logs", "check the logs and then restart the whole cluster please"))
        assertEquals(emptyList(), dictationCorrections("fix the bug", "fix the problem"))
    }

    @Test
    fun aWordIsWrittenTheFixedWayOnceItsBeenFixedTwice() = runTest {
        val vocabulary = DictationVocabulary(InMemoryKeyValueStore())
        vocabulary.learn("run cube flow now", "run Kubeflow now")
        // Once isn't enough: a fix made once may have been a one-off.
        assertEquals("ask cube flow.", vocabulary.apply("ask cube flow.", emptyList()))
        vocabulary.learn("is cube flow up", "is Kubeflow up")
        assertEquals(2, vocabulary.learned.value.single().times)
        assertEquals("ask Kubeflow.", vocabulary.apply("ask cube flow.", emptyList()))
        assertEquals("(Kubeflow) works", vocabulary.apply("(Cube Flow) works", emptyList()))
        // Only whole words.
        assertEquals("cubes flowing", vocabulary.apply("cubes flowing", emptyList()))
    }

    @Test
    fun theLearnedWordsOutliveARestartUntilTheyreForgotten() = runTest {
        val kv = InMemoryKeyValueStore()
        val first = DictationVocabulary(kv)
        first.learn("open magpie", "open Magpie")
        first.learn("check magpie", "check Magpie")
        val again = DictationVocabulary(kv)
        again.load()
        assertEquals("the Magpie page", again.apply("the magpie page", emptyList()))
        again.forget()
        assertTrue(again.learned.value.isEmpty())
        assertEquals("the magpie page", DictationVocabulary(kv).also { it.load() }.apply("the magpie page", emptyList()))
    }

    @Test
    fun knownWordsAreSpelledAsTypedAndToldToTheRecognizer() = runTest {
        val vocabulary = DictationVocabulary(InMemoryKeyValueStore())
        assertEquals("restart Grafana and kubernetes", vocabulary.apply("restart grafana and kubernetes", listOf("Grafana")))
        vocabulary.learn("open magpie", "open Magpie")
        assertEquals(listOf("Grafana", "Magpie"), vocabulary.terms(listOf(" Grafana ", "grafana", "")))
    }
}
