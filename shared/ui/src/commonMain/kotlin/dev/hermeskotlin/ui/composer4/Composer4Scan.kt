package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.ScanText
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.AttachmentPicker
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/*
 * Scan a document into a PDF attachment (composer4, R4-1-11): + › Scan document. The full build opens Google's document
 * scanner (edges found, pages straightened, several pages), which hands back one PDF; the foss build takes the pages with
 * the camera, one after another, and Luna puts them into one PDF. Either way it waits in the composer as one PDF
 * attachment and goes to the gateway only when the message is sent. After Redde's scan-to-PDF (goosehouse-llc/redde,
 * FSL-1.1-MIT): reimplemented, no code copied.
 */

/** Most pages one camera scan takes; Google's scanner is given the same limit. */
const val COMPOSER4_SCAN_MAX_PAGES = 20

/** A scan's file name, from the local time it was made: `Scan 2026-12-18 14.05.pdf`. */
fun composer4ScanName(year: Int, month: Int, day: Int, hour: Int, minute: Int): String =
    "Scan $year-${pad(month)}-${pad(day)} ${pad(hour)}.${pad(minute)}.pdf"

private fun pad(n: Int) = n.toString().padStart(2, '0')

/** A scanned page's long side in pixels: about 200 dpi on A4's 11.7 inches. */
const val COMPOSER4_SCAN_PAGE_LONG_EDGE = 2339

/** A page [widthPx] by [heightPx] at 200 dpi, in PDF points (72 to the inch), each side at least 1. */
fun composer4PdfPageSize(widthPx: Int, heightPx: Int): Pair<Int, Int> =
    (widthPx * 72 / 200).coerceAtLeast(1) to (heightPx * 72 / 200).coerceAtLeast(1)

/** The + sheet's Scan document row, where the picker can scan (Android). */
@Composable
fun Composer4AttachScan(picker: AttachmentPicker, pick: (() -> Unit) -> Unit) {
    if (!picker.canScanDocument) return
    SheetAction(stringResource(Res.string.composer4_scan), Lucide.ScanText, onClick = { pick(picker::scanDocument) })
}

/**
 * The camera scan's pages so far (the foss build, or where Google's scanner can't run): each page small, Add page for
 * the next, and Attach as PDF or Discard. [busy] while the PDF is being made.
 */
@Composable
fun Composer4ScanPagesDialog(
    pages: List<ImageBitmap?>?,
    busy: Boolean,
    onAddPage: () -> Unit,
    onAttach: () -> Unit,
    onDiscard: () -> Unit,
) {
    val shown = pages ?: return
    Dialog(
        visible = true,
        onDismissRequest = onDiscard,
        title = stringResource(Res.string.composer4_scan_pages_title),
        message = pluralStringResource(Res.plurals.composer4_scan_pages, shown.size, shown.size),
        actions = { Composer4ScanPagesActions(shown.size, busy, onAddPage, onAttach, onDiscard) },
    ) { Composer4ScanPagesBody(shown) }
}

/** The dialog's answers: Discard (quiet), Add page, and Attach PDF, the main one. A narrow window (the cover screen)
 * shows Add page as a + button, so all three stay whole on one line. */
@Composable
internal fun RowScope.Composer4ScanPagesActions(pages: Int, busy: Boolean, onAddPage: () -> Unit, onAttach: () -> Unit, onDiscard: () -> Unit) {
    val narrow = composer4ScanNarrow()
    val size = if (narrow) ButtonSize.Small else ButtonSize.Medium
    val canAdd = !busy && pages < COMPOSER4_SCAN_MAX_PAGES
    Button(
        stringResource(Res.string.composer4_scan_discard),
        onClick = onDiscard,
        variant = ButtonVariant.Ghost,
        size = size,
        enabled = !busy,
        modifier = Modifier.align(Alignment.CenterVertically),
    )
    if (narrow) {
        IconButton(
            Lucide.Plus,
            stringResource(Res.string.composer4_scan_add_page),
            onClick = onAddPage,
            enabled = canAdd,
            tint = Theme[colors][text],
            containerColor = Theme[colors][surface2],
            modifier = Modifier.align(Alignment.CenterVertically),
        )
    } else {
        Button(stringResource(Res.string.composer4_scan_add_page), onClick = onAddPage, variant = ButtonVariant.Secondary, enabled = canAdd)
    }
    Button(
        stringResource(Res.string.composer4_scan_attach),
        onClick = onAttach,
        size = size,
        enabled = pages > 0,
        loading = busy,
        modifier = Modifier.align(Alignment.CenterVertically).heightIn(min = if (narrow) MinTouchTarget else 0.dp),
    )
}

/** The window is too narrow for the three answers as labelled pills (the cover screen). */
@Composable
private fun composer4ScanNarrow(): Boolean {
    val width = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp()
    }
    return width > 0.dp && width < 380.dp
}

/** The pages in a row, in order, each numbered on its corner; smaller on a short window (the cover screen). */
@Composable
internal fun Composer4ScanPagesBody(pages: List<ImageBitmap?>) {
    val shape = RoundedCornerShape(Theme[radii][radiusSmall])
    val windowHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()
    }
    // The dialog doesn't scroll: on a short window the pages shrink so its answers stay on screen.
    val compact = windowHeight > 0.dp && windowHeight < 480.dp
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        pages.forEachIndexed { index, page ->
            Box(
                Modifier
                    .width(if (compact) 54.dp else 84.dp)
                    .height(if (compact) 72.dp else 112.dp)
                    .clip(shape)
                    .background(Theme[colors][well], shape)
                    .border(1.dp, Theme[colors][strokeStrong], shape),
            ) {
                if (page != null) {
                    Image(page, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                } else {
                    UnstyledIcon(
                        Lucide.FileText,
                        contentDescription = null,
                        tint = Theme[colors][textSecondary],
                        modifier = Modifier.align(Alignment.Center).size(if (compact) 20.dp else 26.dp),
                    )
                }
                // The page's number on its corner, readable over a photo of a page too.
                // The page's number alone on its corner; its full name for screen readers.
                val name = stringResource(Res.string.composer4_scan_page_number, index + 1)
                Text(
                    (index + 1).toString(),
                    style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][onInverse],
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .background(Theme[colors][inverse], RoundedCornerShape(Theme[radii][radiusSmall]))
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .semantics { contentDescription = name },
                )
            }
        }
    }
    Text(
        stringResource(Res.string.composer4_scan_pages_note),
        style = Theme[typography][caption],
        color = Theme[colors][textSecondary],
    )
}
