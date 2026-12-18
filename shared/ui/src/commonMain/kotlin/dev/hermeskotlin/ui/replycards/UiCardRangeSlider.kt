package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.MinTouchTarget

@Composable
internal fun UiCardRangeSlider(caption: String, shown: String, fraction: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    val currentChange by rememberUpdatedState(onChange)
    val track = Theme[colors][surface3]
    val fill = Theme[colors][accent]
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val style = Theme[typography][dev.hermeskotlin.designsystem.caption]
            val ink = Theme[colors][textSecondary]
            Text(caption, modifier = Modifier.weight(1f), style = style, color = ink)
            Text(shown, style = style, color = ink)
        }
        val control = if (!enabled) Modifier else Modifier
            .semantics { setProgress { currentChange(it.coerceIn(0f, 1f)); true } }
            .pointerInput(Unit) { detectTapGestures { if (size.width > 0) currentChange((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    if (size.width > 0) currentChange((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
        Canvas(Modifier.fillMaxWidth().height(MinTouchTarget).progressSemantics(fraction).then(control)) {
            val y = size.height / 2
            val end = size.width * fraction
            drawLine(track, Offset(0f, y), Offset(size.width, y), strokeWidth = 5.dp.toPx())
            drawLine(fill, Offset(0f, y), Offset(end, y), strokeWidth = 5.dp.toPx())
            drawCircle(fill, 6.dp.toPx(), Offset(end.coerceIn(0f, size.width), y))
        }
    }
}
