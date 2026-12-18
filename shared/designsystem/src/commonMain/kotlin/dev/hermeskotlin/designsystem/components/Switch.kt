package dev.hermeskotlin.designsystem.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.LocalDesktopLayout
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentHigh
import dev.hermeskotlin.designsystem.accentLow
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.lift
import dev.hermeskotlin.designsystem.switchThumbOff
import dev.hermeskotlin.designsystem.switchThumbOn
import dev.hermeskotlin.designsystem.switchTrackOff

/**
 * An on/off track, 50×30 on a phone. Off: a quiet track with a light grey thumb. On: the accent's gold run top to
 * bottom with a cream thumb. It draws only; the row around it owns the click and semantics (`Modifier.toggleable`), so
 * the whole row is one touch target.
 */
@Composable
fun Switch(checked: Boolean, modifier: Modifier = Modifier) {
    val on by animateFloatAsState(if (checked) 1f else 0f)
    val trackOff = Theme[colors][switchTrackOff]
    val fill = Theme[colors][accent]
    val top = lerp(fill, Theme[colors][accentHigh], 0.3f)
    val bottom = lerp(fill, Theme[colors][accentLow], 0.35f)
    val thumb = lerp(Theme[colors][switchThumbOff], Theme[colors][switchThumbOn], on)
    // A desktop's switch is drawn to a mouse's scale, as desktop settings draw theirs; a phone's to a thumb's.
    val desktop = LocalDesktopLayout.current
    val offset by animateDpAsState(if (checked) (if (desktop) 16.dp else 20.dp) else 0.dp)
    Box(
        modifier
            .size(width = if (desktop) 36.dp else 50.dp, height = if (desktop) 20.dp else 30.dp)
            .drawBehind {
                val corner = CornerRadius(size.height / 2)
                drawRoundRect(trackOff, cornerRadius = corner, alpha = 1f - on)
                drawRoundRect(Brush.verticalGradient(listOf(top, bottom)), cornerRadius = corner, alpha = on)
            }
            .padding(if (desktop) 2.dp else 4.dp),
    ) {
        Box(
            Modifier
                .offset(x = offset)
                .size(if (desktop) 16.dp else 22.dp)
                .dropShadow(CircleShape, Shadow(radius = 3.dp, color = Theme[colors][lift], offset = DpOffset(0.dp, 1.dp)))
                .background(thumb, CircleShape),
        )
    }
}
