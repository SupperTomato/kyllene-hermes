package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Hermes Desktop's voice-reply-length tests, in Kotlin. */
class SpokenReplyLengthTest {

    private fun sentence(n: Int) = "Sentence number $n has exactly seven words."

    private val restaurants =
        "Three good downtown Austin options for Saturday dinner are:\n\nHestia — contemporary American, live-fire cooking; a standout choice for an elevated, chef-driven experience.\n\nLa Condesa — upscale Mexican; lively, creative food in the heart of downtown, with dinner reservations available nightly.\n\nRoaring Fork — wood-fired American and Southwestern cuisine; a warm, polished spot known for bold flavors and an energetic atmosphere.\n\nWhich one would you like to choose?"

    private fun spoken(raw: String): String {
        val capped = capSpokenReply(raw)
        return if (capped.cut) "${capped.text} ${cutReplyClosing(capped, "The full answer is in the chat.")}" else capped.text
    }

    private fun words(text: String) = text.split(Regex("""\s+""")).size

    @Test
    fun readsAShortAnswerWhole() {
        val text = "Lisbon is warmest at 24 degrees. Madrid is 12 and Rome is 22."
        assertEquals(CappedReply(text), capSpokenReply(text))
    }

    @Test
    fun cutsALongAnswerAtTheSentenceThatReachesTheBudgetAndTheCutNeverMoves() {
        val long = (1..20).joinToString(" ") { sentence(it) }
        val capped = capSpokenReply(long)
        assertTrue(capped.cut)
        assertTrue(capped.text.endsWith("."))
        assertTrue(words(capped.text) >= LONG_REPLY_WORDS)
        assertTrue(words(capped.text) < LONG_REPLY_WORDS + 7)
        assertEquals(capped.text, capSpokenReply("$long ${sentence(21)}").text)
    }

    @Test
    fun speaksAListAsItsIntroAndFirstItem() {
        val lines = listOf(
            "I compared the five tents you asked about, and the cheapest one that sleeps two is clear.",
            "1. REI Half Dome at 229 dollars, the best value overall.",
            "2. Big Agnes Copper Spur at 449 dollars.",
            "3. Nemo Dagger at 399 dollars.",
            "4. MSR Hubba Hubba at 479 dollars.",
        )
        val capped = capSpokenReply(lines.joinToString("\n"))
        assertEquals(CappedReply("${lines[0]}\n${lines[1]}", cut = true, remainingItems = 3), capped)
    }

    @Test
    fun aReplyOnlyALittlePastTheCapIsSpokenWhole() {
        val capped = capSpokenReply(restaurants)
        assertFalse(capped.cut)
        assertEquals(restaurants, capped.text)
    }

    @Test
    fun aCutAnswerStillEndsOnItsQuestionAfterThePointerToTheChat() {
        val long = restaurants.replace(
            "\n\nWhich one",
            " All three are busy on Saturdays, so book early, and each has a bar that takes walk-ins if the dining room is full. " +
                "Hestia is the priciest of the three, La Condesa the liveliest, and Roaring Fork the easiest for a big group.\n\nWhich one",
        )
        val said = spoken(long)
        assertTrue(capSpokenReply(long).cut)
        for (name in listOf("Hestia", "La Condesa", "Roaring Fork")) assertTrue(name in said, name)
        assertTrue(said.endsWith("The full answer is in the chat. Which one would you like to choose?"), said)
    }

    @Test
    fun optionsToPickFromAreEachNamedEvenPastTheCut() {
        val list = restaurants.replace(Regex("""\n\n(Hestia|La Condesa|Roaring Fork)"""), "\n1. **$1**")
        assertEquals(
            "Three good downtown Austin options for Saturday dinner are:\n" +
                "1. **Hestia** — contemporary American, live-fire cooking; a standout choice for an elevated, chef-driven experience. " +
                "La Condesa, upscale Mexican. Roaring Fork, wood-fired American and Southwestern cuisine. " +
                "The full answer is in the chat. Which one would you like to choose?",
            spoken(list),
        )
    }

    @Test
    fun whatStreamingSpeaksOnlyEverGrowsThroughTheFinalClosing() {
        val sentences = (1..14).map { sentence(it) } + "Which one do you want?"
        var said = ""
        for (k in 1..sentences.size) {
            val next = shortSpokenReply(sentences.take(k).joinToString(" "), "The full answer is in the chat.", complete = false)
            assertTrue(next.startsWith(said))
            said = next
        }
        val final = shortSpokenReply(sentences.joinToString(" "), "The full answer is in the chat.")
        assertTrue(final.startsWith(said))
        assertTrue(final.endsWith("Which one do you want?"))
    }

    @Test
    fun aFinishedReplyALittlePastTheCapIsSpokenWholeThoughStreamingHeldIt() {
        val raw = (1..11).joinToString(" ") { sentence(it) }
        assertTrue(capSpokenReply(raw, streaming = true).cut)
        assertEquals(raw, spoken(raw))
        assertEquals(raw, shortSpokenReply(raw, "In the chat."))
        assertTrue(raw.startsWith(shortSpokenReply(raw, "In the chat.", complete = false)))
    }

    @Test
    fun keepsAFullWidthClosingQuestionOfACutCjkAnswer() {
        val raw = "这里有三家餐厅：\n\n- 甲餐厅：川菜。\n- 乙餐厅：粤菜。\n- 丙餐厅：湘菜。\n\n你想选哪一家？"
        assertEquals("你想选哪一家？", capSpokenReply(raw).ask)
    }

    @Test
    fun aLongAnswerThatAsksNothingIsCutAsBefore() {
        val long = (1..20).joinToString(" ") { sentence(it) }
        val capped = capSpokenReply(long)
        assertEquals("", capped.ask)
        assertEquals(emptyList(), capped.options)
        assertEquals("${capped.text} The full answer is in the chat.", spoken(long))
    }

    @Test
    fun aCodeAnswerIsSpokenAsItsIntro() {
        val raw = "Run this to build it:\n```\n./gradlew build\n```\nThen it's done."
        assertEquals("Run this to build it:", capSpokenReply(raw).text)
    }
}
