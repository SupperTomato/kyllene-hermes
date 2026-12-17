package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The dictation clean-up's fixed word rules, and what was heard kept apart. */
class DictationCleanupTest {

    @Test
    fun fillersGoAndTheSentenceStillCloses() {
        assertEquals("So I think, we should deploy.", cleanDictation("um, so I think, uh, we should deploy, um."))
        assertEquals("Check the logs", cleanDictation("Uh check the logs"))
        // "ER" is a word, not a filler.
        assertEquals("Take him to the ER now", cleanDictation("Take him to the ER now"))
    }

    @Test
    fun aSpokenSelfCorrectionKeepsOnlyTheCorrection() {
        assertEquals("Meet at 3 tomorrow", cleanDictation("Meet at 2, actually 3 tomorrow"))
        assertEquals("Let's do Wednesday.", cleanDictation("Let's do Tuesday, no, Wednesday."))
        assertEquals("Book it for March", cleanDictation("Book it for February, I mean March"))
        assertEquals("Call at 3pm", cleanDictation("Call at 2pm, sorry, 3pm"))
        assertEquals("Meet at 3", cleanDictation("Meet at 2, actually at 3"))
    }

    @Test
    fun notEveryNoIsACorrection() {
        // No pause around it, or "no one": what was said stays.
        assertEquals("I have 2 no 3 is wrong", cleanDictation("I have 2 no 3 is wrong"))
        assertEquals("We had 5, no one came", cleanDictation("We had 5, no one came"))
        // Different kinds of word: a number then a day is not a correction.
        assertEquals("Give me 2, actually Tuesday works", cleanDictation("Give me 2, actually Tuesday works"))
    }

    @Test
    fun numbersAreWrittenAsDigitsWhereThatReadsBetter() {
        assertEquals("We have 25 servers", cleanDictation("we have twenty five servers"))
        assertEquals("There were 305 people", cleanDictation("there were three hundred and five people"))
        assertEquals("Raise it by 5%", cleanDictation("raise it by five percent"))
        assertEquals("Wake me at 7 am", cleanDictation("wake me at seven am"))
        assertEquals("Add 2105 rows", cleanDictation("add two thousand one hundred and five rows"))
        // Small numbers on their own stay words, and so do separate numbers said one after another.
        assertEquals("One of the two people", cleanDictation("one of the two people"))
        assertEquals("Five six seven", cleanDictation("five six seven"))
    }

    @Test
    fun stutteredWordsAndTheJoinsArePutRight() {
        assertEquals("I think the build failed. Can you check?", cleanDictation("I I think the the build failed . can you check ?"))
        assertEquals("Hello, world", cleanDictation("hello ,, world"))
    }

    @Test
    fun otherLanguagesGoThroughAsTheyWereSaid() {
        assertEquals("Bitte prüfe die Logs.", cleanDictation("Bitte prüfe die Logs."))
        assertEquals("检查一下日志。", cleanDictation("检查一下日志。"))
    }

    @Test
    fun whatWasHeardIsKeptApartWhenItChanged() = runTest {
        val kv = InMemoryKeyValueStore()
        var now = 0L
        val log = DictationHeardLog(kv, now = { now++ })
        log.add("same", "same")
        log.add("um deploy", "Deploy")
        repeat(DictationHeardLog.KEEP + 2) { log.add("heard $it", "written $it") }
        assertEquals(DictationHeardLog.KEEP, log.entries.value.size)
        assertEquals("heard ${DictationHeardLog.KEEP + 1}", log.entries.value.first().heard)

        // Read back after a restart; Clear forgets them.
        val again = DictationHeardLog(kv)
        again.load()
        assertEquals(log.entries.value, again.entries.value)
        again.clear()
        assertEquals(emptyList(), DictationHeardLog(kv).also { it.load() }.entries.value)
    }
}
