package dev.hermeskotlin.ui.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The desktop draws an SVG picture in a reply, at a size that fits and with its colours. */
class SvgDecodeTest {

    @Test
    fun anSvgIsDrawnByItsViewBox() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 20 10"><rect width="20" height="10" fill="#ff0000"/></svg>"""
        val bitmap = assertNotNull(decodeScaled(svg.encodeToByteArray(), 400))
        assertEquals(400, bitmap.width)
        assertEquals(200, bitmap.height)
        // Opaque red in the middle: drawn, and scaled over the whole picture.
        assertEquals(0xFFFF0000.toInt(), bitmap.getColor(200, 100))
        assertEquals(0xFFFF0000.toInt(), bitmap.getColor(390, 190))
    }

    @Test
    fun anSvgWithAFixedSizeKeepsItsShape() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="30" height="60"><circle cx="15" cy="30" r="10" fill="blue"/></svg>"""
        val bitmap = assertNotNull(decodeScaled(svg.encodeToByteArray(), 120))
        assertEquals(60, bitmap.width)
        assertEquals(120, bitmap.height)
    }

    @Test
    fun otherBytesAreNotDrawnAsSvg() {
        assertNull(decodeSvgScaled("not a picture".encodeToByteArray(), 100))
    }
}
