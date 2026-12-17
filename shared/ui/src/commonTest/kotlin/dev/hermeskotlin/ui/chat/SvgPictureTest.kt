package dev.hermeskotlin.ui.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An SVG is told from other bytes, and drawn at a size that fits. */
class SvgPictureTest {

    @Test
    fun anSvgIsKnownByItsRootElement() {
        assertTrue(isSvg("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"/>""".encodeToByteArray()))
        assertTrue(isSvg("\uFEFF<?xml version=\"1.0\"?>\n<!-- drawn -->\n<!DOCTYPE svg>\n<svg>\n</svg>".encodeToByteArray()))
        assertFalse(isSvg("<html><body>svg</body></html>".encodeToByteArray()))
        assertFalse(isSvg("Just text about <svg tags".encodeToByteArray()))
        assertFalse(isSvg(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)))
    }

    @Test
    fun anSvgIsDrawnToFitKeepingItsShape() {
        assertEquals(1024 to 512, svgRasterSize(48f, 24f, 1024))
        // A huge view box is still bounded.
        assertEquals(1600 to 800, svgRasterSize(4000f, 2000f, 4096))
        assertNull(svgRasterSize(0f, 10f, 1024))
    }
}
