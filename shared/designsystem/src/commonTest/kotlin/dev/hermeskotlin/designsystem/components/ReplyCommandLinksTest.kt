package dev.hermeskotlin.designsystem.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReplyCommandLinksTest {
    private val names = setOf("compress", "model", "restart")

    @Test
    fun catalogueCommandsInProseAndLoneCodeSpansBecomeLinks() {
        val out = ReplyCommandLinks.link("Run /compress now, or `/model gpt-fixture` to switch.", names)
        assertTrue("[/compress](luna-command:/compress)" in out, out)
        assertTrue("[`/model gpt-fixture`](luna-command:/model%20gpt-fixture)" in out, out)
        assertEquals("/model gpt-fixture", ReplyCommandLinks.commandOf("luna-command:/model%20gpt-fixture"))
    }

    @Test
    fun pathsUnknownWordsAndCodeStayAsWritten() {
        val text = "See /v1/limits, /usr/bin and /unknown. A URL https://example.com/compress and and/compress too.\n\n```\n/compress\n```"
        assertEquals(text, ReplyCommandLinks.link(text, names))
        assertEquals("Run /compress", ReplyCommandLinks.link("Run /compress", emptySet()))
        assertFalse(ReplyCommandLinks.isCommandLine("/compress\nnext", names))
    }

    @Test
    fun theOptionAddsThePassAndItsOffByDefault() {
        val prepared = ReplyMarkdown.prepare("Try /restart.", ReplyMarkdownOptions(commandNames = names))
        assertTrue("luna-command:/restart" in prepared, prepared)
        assertFalse("luna-command:" in ReplyMarkdown.prepare("Try /restart.", ReplyMarkdownOptions()))
    }
}
