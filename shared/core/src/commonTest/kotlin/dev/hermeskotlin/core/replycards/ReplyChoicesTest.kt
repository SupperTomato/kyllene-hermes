package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.replycards.ReplyChoices.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReplyChoicesTest {
    private fun texts(reply: String) = ReplyChoices.parse(reply)?.choices?.map { it.text }

    @Test
    fun numberedListAfterAQuestionBecomesChoices() {
        val offer = ReplyChoices.parse("I can fix this two ways.\n\nWhich do you prefer?\n1. Patch the **parser**\n2) Rewrite the `loader`\n")!!
        assertEquals(Kind.Numbered, offer.kind)
        assertEquals(listOf("Patch the parser", "Rewrite the loader"), offer.choices.map { it.text })
        assertEquals("Which do you prefer?", offer.question)
    }

    @Test
    fun numberedListFollowedByAClosingQuestion() {
        assertEquals(listOf("Redis", "Memcached", "In-process"), texts("Options:\n1. Redis\n2. Memcached\n3. In-process\n\nWhich one should I use?"))
    }

    @Test
    fun stepsWithoutAQuestionAreNotChoices() {
        assertNull(texts("Here are the steps:\n1. Install it\n2. Run it\n3. Check the log"))
    }

    @Test
    fun aListInTheMiddleIsNotChoices() {
        assertNull(texts("Which one?\n1. A\n2. B\n\nI went with A because it is faster and the tests pass."))
    }

    @Test
    fun longItemsAreProseNotChoices() {
        val long = "x".repeat(ReplyChoices.MAX_ITEM_CHARS + 1)
        assertNull(texts("Which?\n1. $long\n2. short"))
    }

    @Test
    fun numbersMustCountUp() {
        assertNull(texts("Which?\n1. A\n3. B"))
    }

    @Test
    fun tooManyItemsAreAList() {
        assertNull(texts("Which?\n" + (1..7).joinToString("\n") { "$it. item $it" }))
    }

    @Test
    fun bulletsThenAQuestion() {
        val offer = ReplyChoices.parse("I found three themes:\n- Dark\n- Light\n- Sepia\n\nWhich one do you want?")!!
        assertEquals(Kind.Bullets, offer.kind)
        assertEquals(listOf("Dark", "Light", "Sepia"), offer.choices.map { it.text })
    }

    @Test
    fun bulletsWithoutAQuestionAreNotChoices() {
        assertNull(texts("Done:\n- Dark\n- Light"))
    }

    @Test
    fun closedQuestionGetsYesNoLater() {
        val offer = ReplyChoices.parse("The service is down. Shall I restart it?")!!
        assertEquals(Kind.YesNo, offer.kind)
        assertEquals("Shall I restart it?", offer.question)
        assertEquals(listOf("Yes, go ahead.", "No, thanks.", "Not now, maybe later."), offer.choices.map { it.text })
        assertEquals(Kind.YesNo, ReplyChoices.parse("Want me to open a PR?")?.kind)
        assertEquals(Kind.YesNo, ReplyChoices.parse("Would you like me to add tests?")?.kind)
    }

    @Test
    fun openQuestionsAndEitherOrAreNotYesNo() {
        assertNull(texts("What should the file be called?"))
        assertNull(texts("Should I use Redis or Postgres?"))
        assertNull(texts("I restarted it."))
    }

    @Test
    fun chineseYesNo() {
        val offer = ReplyChoices.parse("服务已停止。要不要我重启它？")!!
        assertEquals(Kind.YesNo, offer.kind)
        assertEquals("好的，请继续。", offer.choices.first().text)
    }

    @Test
    fun aReplyEndingInCodeOffersNothing() {
        assertNull(texts("Shall I apply this?\n```\npatch\n```"))
        // A list inside a fence is code, not choices.
        assertNull(texts("```\nWhich?\n1. A\n2. B\n```"))
    }

    @Test
    fun aVeryLongLineIsReadInLinearTimeWithoutOverflow() {
        val line = "a".repeat(50_000)
        assertNull(texts(line))
        assertNull(texts("$line?"))
        assertNull(texts("Which?\n1. $line\n2. b"))
        assertNull(texts("- $line\n- b\nWhich?"))
        assertNull(texts("Shall I " + "a or b ".repeat(8_000) + "?"))
        assertNull(texts("**".repeat(25_000)))
    }
}
