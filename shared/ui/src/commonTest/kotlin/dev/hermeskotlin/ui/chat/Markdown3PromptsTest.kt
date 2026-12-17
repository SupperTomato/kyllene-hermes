package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Markdown3PromptsTest {

    @Test
    fun onlyPromptsWithMarkdownAreDrawnAsIt() {
        assertFalse(markdown3LooksLikeMarkdown("What's the weather like tomorrow?"))
        assertFalse(markdown3LooksLikeMarkdown("3 * 4 = 12"))
        assertTrue(markdown3LooksLikeMarkdown("Make this **bold**"))
        assertTrue(markdown3LooksLikeMarkdown("Steps:\n- one\n- two"))
        assertTrue(markdown3LooksLikeMarkdown("run `ls -la`"))
        assertTrue(markdown3LooksLikeMarkdown("# Title"))
    }

    @Test
    fun theComposerMarksKeepEveryCharacter() {
        val text = "# Plan\n**bold** and _it_ and `code` [link](https://e.example)\n- item"
        val marks = markdown3Marks(text)
        assertTrue(marks.all { it.second.first >= 0 && it.second.last < text.length })
        fun covered(kind: Markdown3Mark, part: String) = marks.any { (k, r) -> k == kind && text.substring(r.first, r.last + 1) == part }
        assertTrue(covered(Markdown3Mark.Bold, "bold"))
        assertTrue(covered(Markdown3Mark.Italic, "it"))
        assertTrue(covered(Markdown3Mark.Code, "`code`"))
        assertTrue(covered(Markdown3Mark.Link, "link"))
        assertTrue(covered(Markdown3Mark.Heading, "# Plan"))
        assertTrue(covered(Markdown3Mark.ListMarker, "- "))
        assertTrue(covered(Markdown3Mark.Marker, "**"))
    }

    @Test
    fun markersInsideCodeAreNotStyledAsEmphasis() {
        val text = "`**not bold**`"
        assertTrue(markdown3Marks(text).none { it.first == Markdown3Mark.Bold })
    }

    @Test
    fun boldWrapsTheSelectionAndUnwrapsIt() {
        val state = TextFieldState("make this loud", initialSelection = TextRange(10, 14))
        state.edit { markdown3Wrap("**") }
        assertEquals("make this **loud**", state.text.toString())
        assertEquals(TextRange(12, 16), state.selection)
        state.edit { markdown3Wrap("**") }
        assertEquals("make this loud", state.text.toString())
    }

    @Test
    fun aListPrefixGoesOnEveryLineAndOffAgain() {
        val state = TextFieldState("one\ntwo", initialSelection = TextRange(0, 7))
        state.edit { markdown3LinePrefix("- [ ] ") }
        assertEquals("- [ ] one\n- [ ] two", state.text.toString())
        state.edit {
            selection = TextRange(0, length)
            markdown3LinePrefix("- [ ] ")
        }
        assertEquals("one\ntwo", state.text.toString())
        val numbered = TextFieldState("a\nb", initialSelection = TextRange(0, 3))
        numbered.edit { markdown3LinePrefix("", numbered = true) }
        assertEquals("1. a\n2. b", numbered.text.toString())
    }

    @Test
    fun aCodeBlockAndALink() {
        val code = TextFieldState("see x", initialSelection = TextRange(4, 5))
        code.edit { markdown3CodeBlock() }
        assertEquals("see \n```\nx\n```", code.text.toString())
        val link = TextFieldState("docs", initialSelection = TextRange(0, 4))
        link.edit { markdown3Link() }
        assertEquals("[docs]()", link.text.toString())
        assertEquals(TextRange(7), link.selection)
    }
}
