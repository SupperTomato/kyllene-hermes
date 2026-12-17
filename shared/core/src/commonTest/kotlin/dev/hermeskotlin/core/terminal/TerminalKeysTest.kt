package dev.hermeskotlin.core.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TerminalKeysTest {
    @Test
    fun arrowsFollowTheCursorKeyModeAndModifiers() {
        assertEquals("\u001b[A", TerminalKeys.sequence(TerminalKey.Up))
        assertEquals("\u001bOA", TerminalKeys.sequence(TerminalKey.Up, appCursor = true))
        // As hermes-agent-mobile's touch row: Ctrl 5, Alt 3, both 7, whatever the cursor mode.
        assertEquals("\u001b[1;5D", TerminalKeys.sequence(TerminalKey.Left, TerminalModifiers(ctrl = true), appCursor = true))
        assertEquals("\u001b[1;3C", TerminalKeys.sequence(TerminalKey.Right, TerminalModifiers(alt = true)))
        assertEquals("\u001b[1;7B", TerminalKeys.sequence(TerminalKey.Down, TerminalModifiers(ctrl = true, alt = true)))
    }

    @Test
    fun otherKeys() {
        assertEquals("\u001b", TerminalKeys.sequence(TerminalKey.Escape))
        assertEquals("\t", TerminalKeys.sequence(TerminalKey.Tab))
        assertEquals("\u001b[Z", TerminalKeys.sequence(TerminalKey.Tab, TerminalModifiers(shift = true)))
        assertEquals("\r", TerminalKeys.sequence(TerminalKey.Enter))
        assertEquals("\u007f", TerminalKeys.sequence(TerminalKey.Backspace))
        assertEquals("\u001b[5~", TerminalKeys.sequence(TerminalKey.PageUp))
        assertEquals("\u001b[3;5~", TerminalKeys.sequence(TerminalKey.Delete, TerminalModifiers(ctrl = true)))
        assertEquals("\u001bOP", TerminalKeys.sequence(TerminalKey.F1))
        assertEquals("\u001b[24~", TerminalKeys.sequence(TerminalKey.F12))
    }

    @Test
    fun stickyModifiersChangeOneCharacter() {
        assertEquals("\u0003", TerminalKeys.applyModifiers("c", TerminalModifiers(ctrl = true)))
        assertEquals("\u0003", TerminalKeys.applyModifiers("C", TerminalModifiers(ctrl = true)))
        assertEquals("\u001bx", TerminalKeys.applyModifiers("x", TerminalModifiers(alt = true)))
        assertEquals("\u001b\u0001", TerminalKeys.applyModifiers("a", TerminalModifiers(ctrl = true, alt = true)))
        assertEquals("\u001b", TerminalKeys.applyModifiers("[", TerminalModifiers(ctrl = true)))
        assertEquals("\u0000", TerminalKeys.applyModifiers(" ", TerminalModifiers(ctrl = true)))
        // Longer text (a word, a paste) goes as it is.
        assertEquals("ls", TerminalKeys.applyModifiers("ls", TerminalModifiers(ctrl = true)))
        assertEquals("x", TerminalKeys.applyModifiers("x", TerminalModifiers.None))
    }

    @Test
    fun pasteAndWheel() {
        assertEquals("a\rb", TerminalKeys.paste("a\nb", bracketed = false))
        assertEquals("\u001b[200~a\rb\u001b[201~", TerminalKeys.paste("a\r\nb", bracketed = true))
        // A paste can't end the bracket early.
        assertEquals("\u001b[200~x\u001b[201~", TerminalKeys.paste("x\u001b[201~", bracketed = true))
        assertEquals("\u001b[<64;3;5M", TerminalKeys.wheel(up = true, col = 2, row = 4, sgr = true))
        assertEquals("\u001b[M${(65 + 32).toChar()}${(33).toChar()}${(33).toChar()}", TerminalKeys.wheel(up = false, col = 0, row = 0, sgr = false))
    }

    @Test
    fun touchScrollCarriesTheRemainderAndFlingDecays() {
        val s = TerminalTouchScroll()
        s.begin(100f, 0)
        assertEquals(0, s.move(110f, 20f, 16))
        assertEquals(1, s.move(130f, 20f, 32))
        // Finger moving up scrolls towards newer output.
        assertEquals(-2, s.move(80f, 20f, 48))
        s.begin(0f, 0)
        s.move(40f, 20f, 10)
        val first = s.fling(16, 20f)
        assertTrue(first >= 1)
        var total = 0
        var t = 0
        while (!s.settled && t < 10_000) {
            total += s.fling(16, 20f)
            t += 16
        }
        assertTrue(s.settled)
        assertTrue(total >= 0)
        assertEquals(0, TerminalTouchScroll().apply { begin(0f, 0) }.move(50f, 0f, 5))
    }

    @Test
    fun slashCommands() {
        assertTrue(TerminalSlashCommands.filter("").size == TerminalSlashCommands.all.size)
        assertEquals(listOf("/model"), TerminalSlashCommands.filter("change the model").map { it.command })
        val model = TerminalSlashCommands.all.first { it.command == "/model" }
        assertEquals("/model ", TerminalSlashCommands.typed(model))
        assertEquals("/new", TerminalSlashCommands.typed(TerminalSlashCommands.all.first()))
    }

    @Test
    fun typingDiffBecomesKeys() {
        val s = TerminalTyping.SENTINEL
        assertEquals(0 to "l", TerminalTyping.diff(s, "${s}l"))
        assertEquals(0 to "s", TerminalTyping.diff("${s}l", "${s}ls"))
        // Backspace on an empty line deletes the sentinel: one DEL.
        assertEquals(1 to "", TerminalTyping.diff(s, ""))
        // Autocorrect replacing a word: delete it, type the new one.
        assertEquals(2 to "he", TerminalTyping.diff("${s}teh", "${s}the"))
        assertEquals(1 to "", TerminalTyping.diff("${s}😀", s))
        assertEquals("\u007f\u007fab\r", TerminalTyping.keys(2, "ab\n"))
        assertTrue(TerminalTyping.shouldReset(""))
        assertTrue(TerminalTyping.shouldReset("${s}a\n"))
        assertTrue(!TerminalTyping.shouldReset("${s}abc"))
    }
}
