package dev.hermeskotlin.ui.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDDocumentInformation
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.ByteArrayOutputStream
import java.io.File

/** Fonts with wide coverage that desktops usually have; the first found is embedded (only the glyphs used). */
private val FILES_PDF_FONTS = listOf(
    "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
    "/usr/share/fonts/TTF/DejaVuSans.ttf",
    "/usr/share/fonts/dejavu/DejaVuSans.ttf",
    "/usr/share/fonts/dejavu-sans-fonts/DejaVuSans.ttf",
    "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf",
    "/usr/share/fonts/noto/NotoSans-Regular.ttf",
    "/usr/share/fonts/google-noto/NotoSans-Regular.ttf",
    "/run/host/fonts/truetype/dejavu/DejaVuSans.ttf",
    "C:\\Windows\\Fonts\\arial.ttf",
    "/System/Library/Fonts/Supplemental/Arial.ttf",
    "/Library/Fonts/Arial.ttf",
)

/** PDFBox (the desktop's PDF library) on A4, with a system font where there is one; Helvetica otherwise. */
internal actual suspend fun filesWritePdf(doc: FilesPdfDoc): ByteArray = withContext(Dispatchers.IO) {
    PDDocument().use { pdf ->
        pdf.documentInformation = PDDocumentInformation().apply { title = doc.title }
        val font: PDFont = FILES_PDF_FONTS.map(::File).firstOrNull { it.isFile }
            ?.let { runCatching { PDType0Font.load(pdf, it) }.getOrNull() }
            ?: PDType1Font(Standard14Fonts.FontName.HELVETICA)
        val bold: PDFont = if (font is PDType1Font) PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD) else font
        val margin = 48f
        val box = PDRectangle.A4
        val width = box.width - 2 * margin
        var stream: PDPageContentStream? = null
        var y = 0f

        fun newPage() {
            stream?.close()
            val page = PDPage(box)
            pdf.addPage(page)
            stream = PDPageContentStream(pdf, page)
            y = box.height - margin
        }

        fun line(text: String, f: PDFont, size: Float) {
            val leading = size * 1.3f
            if (stream == null || y - leading < margin) newPage()
            y -= leading
            if (text.isEmpty()) return
            stream!!.beginText()
            stream!!.setFont(f, size)
            stream!!.newLineAtOffset(margin, y)
            stream!!.showText(text)
            stream!!.endText()
        }

        fun paragraph(text: String, f: PDFont, size: Float, after: Float) {
            for (raw in text.lines()) {
                val clean = filesPdfEncodable(raw.replace("\t", "    "), f)
                filesWrap(clean, width) { s -> f.getStringWidth(s) / 1000f * size }.forEach { line(it, f, size) }
            }
            y -= after
        }

        newPage()
        paragraph(doc.title, bold, 18f, 10f)
        doc.sections.forEach { section ->
            section.heading?.let { paragraph(it, bold, 12f, 2f) }
            paragraph(section.body, font, 10.5f, 10f)
        }
        stream?.close()
        ByteArrayOutputStream().also { pdf.save(it) }.toByteArray()
    }
}

/** [text] with every character [font] can't show put as `?`. */
private fun filesPdfEncodable(text: String, font: PDFont): String {
    val out = StringBuilder()
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val s = String(Character.toChars(cp))
        out.append(if (runCatching { font.encode(s) }.isSuccess && Character.getType(cp) != Character.CONTROL.toInt()) s else "?")
        i += Character.charCount(cp)
    }
    return out.toString()
}

/** [text] broken into lines no wider than [width] by [measure], at spaces where it can, mid-word where it must. */
internal fun filesWrap(text: String, width: Float, measure: (String) -> Float): List<String> {
    if (text.isEmpty()) return listOf("")
    val lines = mutableListOf<String>()
    var current = StringBuilder()
    for (word in text.split(' ')) {
        val candidate = if (current.isEmpty()) word else "$current $word"
        if (measure(candidate) <= width) {
            current = StringBuilder(candidate)
            continue
        }
        if (current.isNotEmpty()) lines += current.toString()
        current = StringBuilder()
        var rest = word
        while (measure(rest) > width && rest.length > 1) {
            var cut = rest.length - 1
            while (cut > 1 && measure(rest.substring(0, cut)) > width) cut--
            lines += rest.substring(0, cut)
            rest = rest.substring(cut)
        }
        current.append(rest)
    }
    lines += current.toString()
    return lines
}
