package dev.hermeskotlin.core.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TerminalEmulatorTest {
    private fun emu(cols: Int = 10, rows: Int = 4, replies: MutableList<String> = mutableListOf()) =
        TerminalEmulator(cols, rows, scrollbackMax = 100, respond = { replies += it })

    @Test
    fun printsAndWrapsAtTheEdge() {
        val t = emu()
        t.feed("hello world!")
        assertEquals(listOf("hello worl", "d!", "", ""), t.screenText())
        assertEquals(2, t.cursorX)
        assertEquals(1, t.cursorY)
        // A wrapped row joins the next one when copied.
        assertEquals("hello world!", t.text(0, 0, 1, 9))
    }

    @Test
    fun crLfAndScrollingIntoTheScrollback() {
        val t = emu(rows = 3)
        t.feed("1\r\n2\r\n3\r\n4")
        assertEquals(listOf("2", "3", "4"), t.screenText())
        assertEquals(1, t.scrollbackSize)
        assertEquals("1", t.line(0).text())
    }

    @Test
    fun cursorMovesAndErases() {
        val t = emu()
        t.feed("abcdefghij\u001b[1;3H\u001b[K")
        assertEquals("ab", t.screenText()[0])
        t.feed("\u001b[2;1Hxyz\u001b[2;2H\u001b[1P")
        assertEquals("xz", t.screenText()[1])
        t.feed("\u001b[2J")
        assertTrue(t.screenText().all { it.isEmpty() })
    }

    @Test
    fun sgrColoursAndFlags() {
        val t = emu()
        t.feed("\u001b[1;31mA\u001b[38;5;200mB\u001b[38;2;1;2;3;48;5;4mC\u001b[0mD\u001b[38:2::10:20:30mE")
        val l = t.line(0)
        assertEquals(1, TerminalStyle.foreground(l.styles[0]))
        assertTrue(TerminalStyle.flags(l.styles[0]) and TerminalStyle.BOLD != 0)
        assertEquals(200, TerminalStyle.foreground(l.styles[1]))
        assertEquals(TerminalStyle.TRUE_COLOR or 0x010203, TerminalStyle.foreground(l.styles[2]))
        assertEquals(4, TerminalStyle.background(l.styles[2]))
        assertEquals(TerminalStyle.DEFAULT_COLOR, TerminalStyle.foreground(l.styles[3]))
        assertEquals(0, TerminalStyle.flags(l.styles[3]))
        assertEquals(TerminalStyle.TRUE_COLOR or 0x0A141E, TerminalStyle.foreground(l.styles[4]))
    }

    @Test
    fun alternateScreenKeepsTheMainScreen() {
        val t = emu()
        t.feed("shell$ ")
        t.feed("\u001b[?1049h\u001b[Happ")
        assertTrue(t.altScreen)
        assertEquals("app", t.screenText()[0])
        assertEquals(0, t.scrollbackSize)
        t.feed("\u001b[?1049l")
        assertFalse(t.altScreen)
        assertEquals("shell$", t.screenText()[0])
        assertEquals(7, t.cursorX)
    }

    @Test
    fun scrollRegionScrollsOnlyInside() {
        val t = emu(rows = 4)
        t.feed("top\r\na\r\nb\r\nbottom")
        t.feed("\u001b[2;3r\u001b[3;1H\nnew")
        assertEquals(listOf("top", "b", "new", "bottom"), t.screenText())
        // A region that doesn't start at the top keeps nothing in the scrollback.
        assertEquals(0, t.scrollbackSize)
    }

    @Test
    fun decLineDrawing() {
        val t = emu()
        t.feed("\u001b(0lqk\u001b(Bq")
        assertEquals("┌─┐q", t.screenText()[0])
    }

    @Test
    fun wideCharactersTakeTwoCells() {
        val t = emu()
        t.feed("a中b")
        val l = t.line(0)
        assertEquals('中'.code, l.codes[1])
        assertEquals(TerminalLine.WIDE_TAIL, l.codes[2])
        assertEquals('b'.code, l.codes[3])
        assertEquals("a中b", l.text())
    }

    @Test
    fun utf8SplitAcrossFeeds() {
        val t = emu()
        val bytes = "é€😀".encodeToByteArray()
        for (b in bytes) t.feed(byteArrayOf(b))
        assertEquals("é€😀", t.line(0).text())
    }

    @Test
    fun answersCursorPositionAndAttributes() {
        val replies = mutableListOf<String>()
        val t = emu(replies = replies)
        t.feed("\u001b[2;5H\u001b[6n\u001b[c\u001b[>c")
        assertEquals(listOf("\u001b[2;5R", "\u001b[?1;2c", "\u001b[>0;276;0c"), replies)
    }

    @Test
    fun modesTheKeysAndMouseRead() {
        val t = emu()
        t.feed("\u001b[?1h\u001b[?2004h\u001b[?1002h\u001b[?1006h\u001b[?25l")
        assertTrue(t.appCursorKeys)
        assertTrue(t.bracketedPaste)
        assertEquals(1002, t.mouseTracking)
        assertTrue(t.mouseSgr)
        assertFalse(t.cursorVisible)
        t.feed("\u001bc")
        assertFalse(t.appCursorKeys)
        assertTrue(t.cursorVisible)
    }

    @Test
    fun oscTitleAndColourQuery() {
        val replies = mutableListOf<String>()
        val t = emu(replies = replies)
        t.defaultBackground = 0x102030
        t.feed("\u001b]0;my title\u0007\u001b]11;?\u001b\\")
        assertEquals("my title", t.title)
        assertEquals(listOf("\u001b]11;rgb:1010/2020/3030\u001b\\"), replies)
    }

    @Test
    fun resizeKeepsTheCursorLineAndPullsHistoryBack() {
        val t = emu(cols = 10, rows = 4)
        t.feed("1\r\n2\r\n3\r\n4")
        t.resize(10, 2)
        assertEquals(listOf("3", "4"), t.screenText())
        assertEquals(1, t.cursorY)
        assertEquals(2, t.scrollbackSize)
        t.resize(10, 4)
        assertEquals(listOf("1", "2", "3", "4"), t.screenText())
        assertEquals(3, t.cursorY)
        t.resize(5, 4)
        assertEquals(5, t.line(t.lineCount - 1).size)
    }

    @Test
    fun insertDeleteLinesAndChars() {
        val t = emu(rows = 3)
        t.feed("a\r\nb\r\nc\u001b[2;1H\u001b[L")
        assertEquals(listOf("a", "", "b"), t.screenText())
        t.feed("\u001b[M")
        assertEquals(listOf("a", "b", ""), t.screenText())
        t.feed("\u001b[1;1H\u001b[2@")
        assertEquals("  a", t.screenText()[0])
    }

    @Test
    fun ignoresDcsAndUnknownSequences() {
        val t = emu()
        t.feed("\u001bPq#0;2;0;0;0\u001b\\ok\u001b[?u\u001b[5 q")
        assertEquals("ok", t.screenText()[0])
    }
}
