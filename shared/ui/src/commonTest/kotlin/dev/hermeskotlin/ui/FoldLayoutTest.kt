package dev.hermeskotlin.ui

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FoldLayoutTest {
    @Test
    fun aFlipsCoverScreenIsToldApartFromPhonesAndWideWindows() {
        // A flip phone's outer display, near square and small.
        assertEquals(WindowFit.Cover, windowFitOf(360.dp, 400.dp))
        assertEquals(WindowFit.Phone, windowFitOf(412.dp, 915.dp))
        // A phone on its side is short but wide: not a cover screen.
        assertEquals(WindowFit.Phone, windowFitOf(780.dp, 360.dp))
        assertEquals(WindowFit.Wide, windowFitOf(900.dp, 700.dp))
    }

    @Test
    fun theComposerRisesToJustBelowAHalfClosedHinge() {
        // Window 2000 px tall, hinge from 990 to 1010, composer 300 px at the bottom: it moves up by 690 px.
        assertEquals(690f, tableTopLiftPx(bottom = 2000f, height = 300f, hingeBottom = 1010f))
        // Already reaching over the hinge: it stays.
        assertEquals(0f, tableTopLiftPx(bottom = 2000f, height = 1200f, hingeBottom = 1010f))
    }

    @Test
    fun postures() {
        val tableTop = FoldHinge(halfOpened = true, horizontal = true, 0f, 990f, 1080f, 1010f)
        assertTrue(tableTop.tableTop)
        assertFalse(tableTop.book)
        val book = FoldHinge(halfOpened = false, horizontal = false, 900f, 0f, 920f, 2000f)
        assertFalse(book.tableTop)
        assertTrue(book.book)
    }
}
