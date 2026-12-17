package dev.hermeskotlin.designsystem.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Very long lines in a reply (minified JSON, a long link): the link pattern every pass uses to keep links whole used to
 * recurse once per character on Java's regex engine and threw StackOverflowError from about 5,000 characters.
 */
class ReplyMarkdownLongLineTest {
    @Test
    fun aLongLineAfterABracketDoesNotStopThePasses() {
        val json = "Data: [" + "{\"k\":1},".repeat(5_000)
        val out = ReplyMarkdown.prepare("$json\n\nsee @session:work/20260101_abc123 next")
        assertTrue(out.startsWith(json))
        assertTrue("(${ReplyMarkdown.SESSION}work%2F20260101_abc123)" in out)
    }

    @Test
    fun aLongLinkIsStillOneLink() {
        val link = "[" + "a".repeat(50_000) + "](https://example.com/" + "b".repeat(50_000) + ")"
        assertEquals(listOf(0 until link.length), linkRanges("$link tail").filter { it.first == 0 })
    }

    @Test
    fun linksAreFoundAsBefore() {
        val text = "see [a [b] c](https://x/y_(z)) and ![img](x.png \"t\") then [d](e f) and [g]\n(h)"
        assertEquals(
            listOf("[a [b] c](https://x/y_(z))", "![img](x.png \"t\")"),
            linkRanges(text).map { text.substring(it) },
        )
    }

    @Test
    fun codeSpansAreFoundAsBefore() {
        val text = "a `b` c ``d ` e`` f ```g``` h `unclosed"
        assertEquals(listOf("`b`", "``d ` e``", "```g```"), codeSpans(text).map { text.substring(it) })
    }

    @Test
    fun drawingGivesWhatPrepareGives() {
        assertEquals("plain reply", ReplyMarkdown.prepareOrKeep("plain reply"))
        val rules = listOf(ReplyAutoLinkRule("T-(\\d+)", "https://example.com/t/\$1"))
        assertEquals(
            ReplyMarkdown.prepare("see T-42", ReplyMarkdownOptions(autoLinkRules = rules)),
            ReplyMarkdown.prepareOrKeep("see T-42", ReplyMarkdownOptions(autoLinkRules = rules)),
        )
    }

    @Test
    fun aPassThatThrowsLeavesTheReplyAsWritten() {
        // A rule of the user's own whose pattern recurses per character runs Java's regex engine out of stack on a
        // long run, even under the 60,000-character cap for rules (scratch merge/probe/RuleRegexProbe.java: it does
        // at 1 MB and at 8 MB of stack). Drawing then shows the reply as written instead of failing.
        val options = ReplyMarkdownOptions(autoLinkRules = listOf(ReplyAutoLinkRule("(?:a|b)+", "https://example.com/\$0")))
        val reply = "a".repeat(59_000)
        val direct = runCatching { ReplyMarkdown.prepare(reply, options) }
        assertEquals(direct.getOrDefault(reply), ReplyMarkdown.prepareOrKeep(reply, options))
    }
}
