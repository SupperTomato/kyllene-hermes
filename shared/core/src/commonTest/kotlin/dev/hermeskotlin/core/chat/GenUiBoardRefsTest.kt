package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.voice.readAloudText
import dev.hermeskotlin.core.voice.speakableText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Port of upstream #691's ReplyMediaTest additions, plus the voice: a board tag is never said. */
class GenUiBoardRefsTest {

    @Test
    fun genUiBoardsCoexistWithAnHtmlPreviewAndLeaveExamplesInert() {
        val reply = "Charts:\r\n::preview{file=\"/tmp/webgl.html\"}\r\n" +
            "::blocks{id=\"7f3a09bc\"}\r\n::blocks{id=\"0badc0de\"}\r\n" +
            "> ::blocks{id=\"12345678\"}\r\n" +
            "```text\r\n::blocks{id=\"cafef00d\"}\r\n```\r\n" +
            "::blocks{id=\"../bad\"}\r\n::blocks{id=\"12345678\""
        val (display, boards) = extractGenUiBoards(reply)
        val (text, media) = extractReplyMedia(display)

        assertEquals(listOf("7f3a09bc", "0badc0de"), boards)
        assertEquals(ReplyMedia("/tmp/webgl.html", "webgl.html", isImage = false, preview = true), media.single())
        assertTrue(text.contains("> ::blocks{id=\"12345678\"}"))
        assertTrue(text.contains("::blocks{id=\"cafef00d\"}"))
        assertTrue(text.contains("::blocks{id=\"../bad\"}"))
        assertTrue(text.endsWith("::blocks{id=\"12345678\""))
        assertFalse(text.contains("7f3a09bc"))
    }

    @Test
    fun aReplyMountsAtMostThreeBoardsAndKeepsAdditionalReferencesInItsText() {
        val ids = listOf("11111111", "22222222", "11111111", "33333333", "44444444")
        val reply = ids.joinToString("\n") { """::blocks{id="$it"}""" }
        val (display, boards) = extractGenUiBoards(reply)

        assertEquals(listOf("11111111", "22222222", "33333333"), boards)
        assertEquals("""::blocks{id="44444444"}""", display)
    }

    @Test
    fun ordinaryAndPreviewOnlyRepliesPassThroughTheBoardParser() {
        val reply = "Charts:\r\n::preview{file=\"/tmp/webgl.html\"}\r\n"
        assertEquals(reply to emptyList(), extractGenUiBoards(reply))
    }

    @Test
    fun aLongReplyOnOneLineParsesWithoutOverflowingTheStack() {
        val reply = "::blocks{id=\"7f3a09bc\"}\n" + "a{b}".repeat(50_000)
        assertEquals(listOf("7f3a09bc"), extractGenUiBoards(reply).second)
        assertEquals("x", withoutGenUiBoardLines("x"))
    }

    @Test
    fun aVoiceNeverReadsABoardTagEvenWhereNoBoardIsDrawn() {
        val reply = "Here is your plan.\n\n::blocks{id=\"7f3a09bc\"}\n\n::blocks{id=\"not-an-id\"}\n\nEnjoy."
        assertEquals("Here is your plan. Enjoy.", speakableText(reply))
        assertEquals("", readAloudText("::blocks{id=\"7f3a09bc\"}"))
    }
}
