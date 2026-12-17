package dev.hermeskotlin.ui.files

import kotlinx.coroutines.runBlocking
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FilesPdfDesktopTest {

    @Test
    fun aLongChatIsLaidOutOnSeveralA4Pages() = runBlocking {
        val body = (1..200).joinToString("\n") { "Line $it of a long reply that keeps going." }
        val bytes = filesWritePdf(FilesPdfDoc("Long chat", listOf(FilesPdfSection("You", "Hello"), FilesPdfSection("Hermes", body))))
        Loader.loadPDF(bytes).use { pdf ->
            assertTrue(pdf.numberOfPages >= 3, "pages: ${pdf.numberOfPages}")
            assertEquals(595f, pdf.getPage(0).mediaBox.width, 1f)
            val text = PDFTextStripper().getText(pdf)
            assertTrue("Long chat" in text)
            assertTrue("Line 200 of a long reply" in text)
        }
    }

    @Test
    fun linesBreakAtSpacesAndLongWordsAreCut() {
        val measure = { s: String -> s.length.toFloat() }
        assertEquals(listOf("aaa bbb", "ccc"), filesWrap("aaa bbb ccc", 7f, measure))
        assertEquals(listOf("abcde", "fgh"), filesWrap("abcdefgh", 5f, measure))
        assertEquals(listOf(""), filesWrap("", 5f, measure))
    }
}
