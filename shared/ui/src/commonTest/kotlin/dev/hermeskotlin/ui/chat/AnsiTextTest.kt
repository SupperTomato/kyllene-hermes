package dev.hermeskotlin.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Terminal output's ANSI escapes read as colour (SGR) and dropped otherwise, so no `[0m` noise shows. */
class AnsiTextTest {

    @Test
    fun plainTextIsOneUnstyledRun() {
        assertEquals(listOf(AnsiRun("all good\n", AnsiStyle())), parseAnsi("all good\n"))
        assertFalse(hasAnsi("all good"))
    }

    @Test
    fun colourCodesStyleTheTextAndResetEndsThem() {
        val runs = parseAnsi("\u001B[32mPASS\u001B[0m done \u001B[1;31mFAIL\u001B[m")

        assertEquals(
            listOf(
                AnsiRun("PASS", AnsiStyle(foreground = AnsiColor.Indexed(2))),
                AnsiRun(" done ", AnsiStyle()),
                AnsiRun("FAIL", AnsiStyle(foreground = AnsiColor.Indexed(1), bold = true)),
            ),
            runs,
        )
    }

    @Test
    fun brightIndexedAndTrueColoursAreRead() {
        assertEquals(AnsiColor.Indexed(9), parseAnsi("\u001B[91mx").single().style.foreground)
        assertEquals(AnsiColor.Indexed(208), parseAnsi("\u001B[38;5;208mx").single().style.foreground)
        assertEquals(AnsiColor.Rgb(10, 20, 30), parseAnsi("\u001B[48;2;10;20;30mx").single().style.background)
        // A colon-separated form, as some tools write it.
        assertEquals(AnsiColor.Indexed(42), parseAnsi("\u001B[38:5:42mx").single().style.foreground)
    }

    @Test
    fun otherEscapesAreDroppedNotShown() {
        val text = "\u001B]0;my title\u0007\u001B[2K\u001B[1Gprogress 100%\u001B[?25h\u001B(B ok"

        assertEquals("progress 100% ok", stripAnsi(text))
    }

    @Test
    fun aCutOffEscapeAtTheEndIsDropped() {
        assertEquals("tail", stripAnsi("tail\u001B[3"))
    }

    @Test
    fun theStyledTextKeepsEveryCharacterAndColoursTheRuns() {
        val text = ansiAnnotated(parseAnsi("a\u001B[31mb\u001B[1mc\u001B[0md"), AnsiPalette.Dark)

        assertEquals("abcd", text.text)
        val red = AnsiPalette.Dark.color(AnsiColor.Indexed(1))
        val styles = text.spanStyles.sortedBy { it.start }
        assertEquals(listOf(1 to 2, 2 to 3), styles.map { it.start to it.end })
        assertTrue(styles.all { it.item.color == red })
        assertEquals(FontWeight.Bold, styles[1].item.fontWeight)
    }

    @Test
    fun theColourCubeAndGreysAreWorkedOut() {
        assertEquals(Color(255, 0, 0), AnsiPalette.Light.color(AnsiColor.Indexed(196)))
        assertEquals(Color(8, 8, 8), AnsiPalette.Light.color(AnsiColor.Indexed(232)))
    }
}
