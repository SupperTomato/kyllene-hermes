package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.DialogCard
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.ui.chat.AttachSheet
import dev.hermeskotlin.ui.chat.AttachmentPicker
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals

/** Scan document: where + offers it, the scan's name, and the camera pages' dialog. */
@OptIn(ExperimentalTestApi::class)
class Composer4ScanTest {

    private class Picker(override val canScanDocument: Boolean) : AttachmentPicker {
        var scans = 0
        override fun pickPhotos() {}
        override fun takePhoto() {}
        override fun pickFiles() {}
        override fun scanDocument() { scans++ }
    }

    @Test
    fun aScanIsNamedForWhenItWasMade() {
        assertEquals("Scan 2026-12-08 09.05.pdf", composer4ScanName(2026, 12, 8, 9, 5))
    }

    @Test
    fun aPageIsSizedAt200Dpi() {
        // A4 at 200 dpi is 1654 x 2339 px: about 595 x 842 points.
        assertEquals(595 to 842, composer4PdfPageSize(1654, 2339))
        assertEquals(842 to 595, composer4PdfPageSize(2339, 1654))
        assertEquals(1 to 1, composer4PdfPageSize(1, 0))
    }

    @Test
    fun plusOffersScanDocumentOnlyWhereThePickerCanScan() = runComposeUiTest {
        val scanning = Picker(canScanDocument = true)
        setContent { hermesTheme(AccentPalette.Gold)(ColorScheme.Dark) { AttachSheet(visible = true, onDismiss = {}, picker = scanning) } }
        waitForIdle()
        onNodeWithText("Scan document").assertExists()
    }

    @Test
    fun noScanRowWithoutAScanner() = runComposeUiTest {
        setContent { hermesTheme(AccentPalette.Gold)(ColorScheme.Dark) { AttachSheet(visible = true, onDismiss = {}, picker = Picker(canScanDocument = false)) } }
        waitForIdle()
        onNodeWithText("Scan document").assertDoesNotExist()
    }

    @Test
    fun thePagesDialog() {
        val pages: List<ImageBitmap?> = listOf(null, null, null)
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            for ((name, w, h) in listOf(Triple("phone", 412, 420), Triple("cover", 340, 350))) {
                magpieLunaSnapshot("composer4-scan-pages-$name-$mode", w, h, dark) {
                    Box(Modifier.padding(16.dp)) {
                        DialogCard(
                            title = "Scanned pages",
                            message = "3 pages. Add the next one, or attach them as one PDF.",
                            actions = {
                                Button("Discard", onClick = {}, variant = ButtonVariant.Ghost)
                                Button("Add page", onClick = {}, variant = ButtonVariant.Secondary)
                                Button("Attach PDF", onClick = {})
                            },
                        ) { Composer4ScanPagesBody(pages) }
                    }
                }
            }
        }
    }
}
