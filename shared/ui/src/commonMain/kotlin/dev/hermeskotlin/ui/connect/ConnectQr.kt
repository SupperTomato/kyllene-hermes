package dev.hermeskotlin.ui.connect

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** [text] as a QR code's modules, row by row (true is dark), without the quiet zone; null when it can't be one. */
expect fun connectQrModules(text: String): List<BooleanArray>?

/**
 * [text] as a QR code, dark on white with its quiet zone whatever the theme (a scanner reads dark on light), square.
 * [description] is what a screen reader says for it.
 */
@Composable
internal fun ConnectQrCode(text: String, description: String, modifier: Modifier = Modifier) {
    val modules = remember(text) { connectQrModules(text) } ?: return
    Canvas(modifier.aspectRatio(1f).semantics { contentDescription = description }) {
        val count = modules.size + 2 * CONNECT_QR_QUIET
        val cell = size.minDimension / count
        drawRect(Color.White)
        for ((y, row) in modules.withIndex()) {
            for ((x, dark) in row.withIndex()) {
                if (!dark) continue
                // A hair over a cell, so neighbours meet without seams at fractional sizes.
                drawRect(
                    Color.Black,
                    topLeft = Offset((x + CONNECT_QR_QUIET) * cell, (y + CONNECT_QR_QUIET) * cell),
                    size = Size(cell + 0.5f, cell + 0.5f),
                )
            }
        }
    }
}

/** The quiet zone around a QR code, in modules, as the standard asks. */
private const val CONNECT_QR_QUIET = 4
