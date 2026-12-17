package dev.hermeskotlin.ui.files

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Android's own PdfDocument: text laid out with StaticLayout, line by line, onto as many A4 pages as it takes. */
internal actual suspend fun filesWritePdf(doc: FilesPdfDoc): ByteArray = withContext(Dispatchers.Default) {
    val pdf = PdfDocument()
    val pageWidth = 595
    val pageHeight = 842
    val margin = 48f
    val width = (pageWidth - 2 * margin).toInt()
    val titlePaint = TextPaint().apply { isAntiAlias = true; textSize = 18f; typeface = Typeface.DEFAULT_BOLD; color = Color.BLACK }
    val headPaint = TextPaint().apply { isAntiAlias = true; textSize = 12f; typeface = Typeface.DEFAULT_BOLD; color = Color.DKGRAY }
    val bodyPaint = TextPaint().apply { isAntiAlias = true; textSize = 10.5f; color = Color.BLACK }
    var pageNumber = 0
    var page: PdfDocument.Page? = null
    var y = 0f

    fun newPage() {
        page?.let(pdf::finishPage)
        pageNumber++
        page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        y = margin
    }

    fun layout(text: String, paint: TextPaint): StaticLayout =
        if (Build.VERSION.SDK_INT >= 23) {
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.15f).build()
        } else {
            @Suppress("DEPRECATION")
            StaticLayout(text, paint, width, Layout.Alignment.ALIGN_NORMAL, 1.15f, 0f, false)
        }

    fun draw(text: String, paint: TextPaint, after: Float) {
        if (text.isEmpty()) return
        val l = layout(text, paint)
        for (line in 0 until l.lineCount) {
            val top = l.getLineTop(line)
            val bottom = l.getLineBottom(line)
            val height = (bottom - top).toFloat()
            if (page == null || y + height > pageHeight - margin) newPage()
            val canvas = page!!.canvas
            canvas.save()
            canvas.translate(margin, y - top)
            canvas.clipRect(0f, top.toFloat(), width.toFloat(), bottom.toFloat())
            l.draw(canvas)
            canvas.restore()
            y += height
        }
        y += after
    }

    newPage()
    draw(doc.title, titlePaint, 14f)
    doc.sections.forEach { section ->
        section.heading?.let { draw(it, headPaint, 4f) }
        draw(section.body, bodyPaint, 14f)
    }
    page?.let(pdf::finishPage)
    val out = ByteArrayOutputStream()
    try {
        pdf.writeTo(out)
    } finally {
        pdf.close()
    }
    out.toByteArray()
}
