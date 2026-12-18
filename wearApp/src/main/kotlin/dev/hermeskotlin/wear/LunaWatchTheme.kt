package dev.hermeskotlin.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text

/*
 * Luna's Moonlight look on the watch: the Night side of the design (DESIGN.md), drawn on an OLED black so the round
 * screen's edge disappears, with the moonglow at the top right and a periwinkle wash at the top left, as the mockup's
 * watch (luna-moonlight.html, `.watch`). The watch has no Dawn: it is always dark.
 */

/** The watch face's ground: the mockup's `#05070C`, nearly black, so the screen's edge doesn't show. */
internal val LunaWatchSky = Color(0xFF05070C)

/** Moonlight gold (`--gold`), its light and deep ends (`--gold-hi`, `--gold-lo`), and what's written on it. */
internal val LunaGold = Color(0xFFF2CE86)
internal val LunaGoldHigh = Color(0xFFFFEFCB)
internal val LunaGoldLow = Color(0xFFC2913F)
internal val LunaOnGold = Color(0xFF1D1405)

/** Gold as text on the dark (`--gold-text`). */
internal val LunaGoldText = Color(0xFFF6DBA5)

/** Gold at 13 % on the watch's ground, opaque (`--gold-soft`): a picked row or tab. */
internal val LunaGoldSoft = Color(0xFF26231C)

/** Glass on the watch: white at 8 % over the ground, opaque so the list's scaling keeps it even (`.wchip`). */
internal val LunaWatchGlass = Color(0xFF191B21)

/** A step up from [LunaWatchGlass], for a control on glass. */
internal val LunaWatchGlass2 = Color(0xFF23262E)

/** Night's success (`--success`): answering a ring. */
internal val LunaSuccess = Color(0xFF7BD8A4)

/** What's written on the danger and success fills. */
internal val LunaOnDanger = Color(0xFF3A0B0B)
internal val LunaOnSuccess = Color(0xFF062414)

/** Sora, the design's heading face: the watch's titles and the tile's name. */
internal val Sora = FontFamily(Font(R.font.sora_semibold, FontWeight.SemiBold))

/** A heading in Sora, as the phone's `heading` style (18/22 there; a watch's are a little smaller). */
internal fun sora(size: Int, color: Color = Text1, line: Int = 0) =
    TextStyle(fontFamily = Sora, fontSize = size.sp, fontWeight = FontWeight.SemiBold, color = color, lineHeight = if (line > 0) line.sp else (size * 1.25f).sp)

/** A gold sphere, lit from the top left (the mockup's `.wbig` and the phone's Talk button). */
internal fun goldSphere(size: Float): Brush = Brush.radialGradient(
    0f to Color(0xFFFFF6DC), 0.52f to LunaGold, 1f to LunaGoldLow,
    center = Offset(size * 0.34f, size * 0.28f), radius = size * 0.85f,
)

/** The gold fill of a primary pill, lit from the top left (the design's `.btn.gold`, `.wpill`). */
internal fun goldPillBrush(width: Float, height: Float): Brush = Brush.radialGradient(
    0f to LunaGoldHigh, 0.58f to LunaGold, 1f to LunaGoldLow,
    center = Offset(width * 0.3f, 0f), radius = maxOf(width, height) * 0.95f,
)

/**
 * The sky behind every watch screen: [LunaWatchSky] with the warm moonglow at the top right and the periwinkle wash at
 * the top left, as the mockup's watch draws them (`radial-gradient(80% 60% at 72% 4%, …)` and `(70% 50% at 10% 10%, …)`).
 */
internal fun Modifier.lunaWatchSky(): Modifier = drawBehind {
    drawRect(LunaWatchSky)
    val w = size.width
    val h = size.height
    drawRect(Brush.radialGradient(listOf(LunaGold.copy(alpha = 0.2f), Color.Transparent), center = Offset(w * 0.72f, h * 0.04f), radius = w * 0.62f))
    drawRect(Brush.radialGradient(listOf(Color(0xFF7888FF).copy(alpha = 0.14f), Color.Transparent), center = Offset(w * 0.10f, h * 0.10f), radius = w * 0.5f))
}

/**
 * The home's one primary action, "Tap to talk": a 36dp gold pill with a mic, as the mockup's watch draws it (`.wpill`).
 * [gold] false draws it as glass, for Stop while Hermes works or speaks.
 */
@Composable
internal fun LunaWatchPill(label: String, icon: Int?, gold: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    val ink = if (gold) LunaOnGold else Text1
    Box(
        modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .then(
                if (gold) Modifier.drawBehind { drawRect(goldPillBrush(size.width, size.height)) }
                else Modifier.background(LunaWatchGlass2),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
            Text(label, style = geist(13, FontWeight.SemiBold, ink, line = 16), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
