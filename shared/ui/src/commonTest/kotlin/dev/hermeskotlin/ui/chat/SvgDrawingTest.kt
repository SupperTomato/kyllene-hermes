package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.chat.ReplyMedia
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SvgDrawingTest {

    @Test
    fun gatewayAndDataDrawingsAreDrawnButWebOnesStayPictures() {
        assertTrue(ReplyMedia("/out/chart.svg", "chart.svg", isImage = true).isSvgDrawing())
        assertTrue(ReplyMedia("~/out/Chart.SVG", "Chart.SVG", isImage = true).isSvgDrawing())
        assertTrue(ReplyMedia("data:image/svg+xml;base64,PHN2Zy8+", "drawing", isImage = true).isSvgDrawing())
        assertTrue(ReplyMedia("https://cdn.example/x.svg", "x.svg", isImage = true, generated = true).isSvgDrawing())
        // A web drawing keeps the picture path, which waits for a tap before it fetches.
        assertFalse(ReplyMedia("https://example.com/logo.svg", "logo.svg", isImage = true).isSvgDrawing())
        assertFalse(ReplyMedia("/out/chart.png", "chart.png", isImage = true).isSvgDrawing())
        assertFalse(ReplyMedia("/out/chart.svg", "chart.svg", isImage = false).isSvgDrawing())
    }

    @Test
    fun theDrawingIsAnImageFromADataUrlSoItsScriptsNeverRun() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>"""
        val page = svgDocument(svg)
        assertTrue("<img" in page)
        assertFalse("<script" in page)
        assertTrue(Base64.encode(svg.encodeToByteArray()) in page)
    }

    @Test
    fun dataUrlsDecodeBase64AndPercentEncoding() {
        assertContentEquals("<svg/>".encodeToByteArray(), svgDataBytes("data:image/svg+xml;base64,PHN2Zy8+"))
        assertContentEquals("<svg a='é'/>".encodeToByteArray(), svgDataBytes("data:image/svg+xml,%3Csvg%20a='%C3%A9'/%3E"))
        assertNull(svgDataBytes("/out/chart.svg"))
        assertNull(svgDataBytes("data:image/svg+xml;base64,@@@"))
    }
}
