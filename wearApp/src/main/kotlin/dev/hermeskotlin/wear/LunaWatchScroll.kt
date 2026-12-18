package dev.hermeskotlin.wear

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState

internal val LunaWatchScrollPadding = PaddingValues(top = 28.dp, bottom = 40.dp)

/** Fade the passing rows into the sky before the bezel cuts them. At either end, the padding leaves the last row clear. */
internal fun Modifier.watchScrollEdges(state: TransformingLazyColumnState): Modifier = drawWithCache {
    val top = Brush.verticalGradient(
        0f to Color.Transparent, 0.45f to Color.Transparent, 1f to Color.Black,
        endY = 40.dp.toPx(),
    )
    val bottomHeight = 54.dp.toPx()
    val bottomY = size.height - bottomHeight
    val bottom = Brush.verticalGradient(
        0f to Color.Black, 0.43f to Color.Transparent, 1f to Color.Transparent,
        startY = bottomY, endY = size.height,
    )
    val bounds = Rect(Offset.Zero, size)
    val paint = Paint()
    onDrawWithContent {
        val fadeTop = state.canScrollBackward
        val fadeBottom = state.canScrollForward
        if (!fadeTop && !fadeBottom) {
            drawContent()
            return@onDrawWithContent
        }
        // Mask only the list. The scaffold's sky, time and scroll indicator stay fully visible.
        drawIntoCanvas { canvas ->
            canvas.saveLayer(bounds, paint)
            drawContent()
            if (fadeTop) drawRect(top, size = Size(size.width, 40.dp.toPx()), blendMode = BlendMode.DstIn)
            if (fadeBottom) drawRect(bottom, topLeft = Offset(0f, bottomY), size = Size(size.width, bottomHeight), blendMode = BlendMode.DstIn)
            canvas.restore()
        }
    }
}
