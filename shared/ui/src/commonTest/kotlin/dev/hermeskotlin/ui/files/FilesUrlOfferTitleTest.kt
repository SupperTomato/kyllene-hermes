package dev.hermeskotlin.ui.files

import dev.hermeskotlin.core.media.LinkPreview
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A pasted link's title is read from the web only while link previews are on, as for links in replies. */
class FilesUrlOfferTitleTest {
    @Test
    fun nothingIsFetchedWhileLinkPreviewsAreOff() = runTest {
        var reads = 0
        val shown = filesUrlOfferTitle("https://example.com/reset?token=once", previewsOn = false) {
            reads++
            LinkPreview(it, "Reset your password", "", null)
        }
        assertNull(shown)
        assertEquals(0, reads)
    }

    @Test
    fun withLinkPreviewsOnThePageTitleShows() = runTest {
        var reads = 0
        val shown = filesUrlOfferTitle("https://example.com/a", previewsOn = true) {
            reads++
            LinkPreview(it, "A page", "", null)
        }
        assertEquals("A page", shown)
        assertEquals(1, reads)
    }

    @Test
    fun aBlankTitleOrAFailedReadShowsTheHost() = runTest {
        assertNull(filesUrlOfferTitle("https://example.com/a", previewsOn = true) { LinkPreview(it, "  ", "", null) })
        assertNull(filesUrlOfferTitle("https://example.com/a", previewsOn = true) { error("offline") })
    }
}
