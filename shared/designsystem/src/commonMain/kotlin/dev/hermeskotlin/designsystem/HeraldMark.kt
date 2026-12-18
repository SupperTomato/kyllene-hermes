package dev.hermeskotlin.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The mark's own gold, the colour of its glow, kept whatever accent the app is drawn in. */
val LunaMarkGold = Color(0xFFF2CE86)

/** The app mark's glow colour (the name is from before Luna; it is the moon's gold now, [LunaMarkGold]). */
val HeraldBrandBlue = LunaMarkGold

/**
 * The Luna crescent's outline on a 48-unit grid (the design's `#g-logo` symbol): a disc at (23, 25) of radius 17 with
 * the disc at (31.5, 17.5) of radius 13.5 taken out of it, as two arcs meeting where the circles cross.
 */
internal const val LUNA_CRESCENT_PATH = "M21.871,8.038A17,17 0,1 0,39.690,28.232A13.5,13.5 0,0 1,21.871,8.038Z"

/** The small four-point sparkle off the crescent's horns, on the same grid. */
internal const val LUNA_SPARKLE_PATH = "M37,6.5l1.3,3.4 3.4,1.3 -3.4,1.3L37,15.9l-1.3,-3.4 -3.4,-1.3 3.4,-1.3Z"

/** The gold the crescent is filled with at Night, lit from the top left (the design's `#lg-gold`). */
private val goldNight = Brush.linearGradient(
    0f to Color(0xFFFFF4D6), 0.5f to Color(0xFFF2CE86), 1f to Color(0xFFC2913F),
    start = Offset(6f, 8f), end = Offset(40f, 42f),
)

/** The deeper gold for Dawn's paper (the design's `#lg-gold-d`). */
private val goldDawn = Brush.linearGradient(
    0f to Color(0xFFEDBE62), 0.55f to Color(0xFFD19A3A), 1f to Color(0xFF9E6716),
    start = Offset(6f, 8f), end = Offset(40f, 42f),
)

private fun crescent(name: String, fill: Brush, sparkle: Brush) =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 48f, viewportHeight = 48f)
        .addPath(addPathNodes(LUNA_CRESCENT_PATH), fill = fill)
        .addPath(addPathNodes(LUNA_SPARKLE_PATH), fill = sparkle)
        .build()

/**
 * Luna's crescent alone, in its own gold (draw it as an image, never tinted): beside the wordmark in a top bar, in a
 * sheet's header. [lunaCrescent] picks Night's or Dawn's gold; [LunaCrescentMono] is one colour, for tinting.
 */
val LunaCrescentNight: ImageVector by lazy { crescent("LunaCrescentNight", goldNight, goldNight) }
val LunaCrescentDawn: ImageVector by lazy { crescent("LunaCrescentDawn", goldDawn, goldDawn) }
val LunaCrescentMono: ImageVector by lazy { crescent("LunaCrescentMono", SolidColor(Color.Black), SolidColor(Color.Black)) }

/** The crescent in the gold that suits the ground: Night's on a dark one, Dawn's deeper gold on a light one. */
fun lunaCrescent(dark: Boolean): ImageVector = if (dark) LunaCrescentNight else LunaCrescentDawn

/**
 * The app mark, Luna's crescent with its sparkle in moonlit gold on a night-blue tile (draw it as an image, never
 * tinted). It is the launcher icon (ic_launcher_background.xml under ic_launcher_foreground.xml) as the launcher shows
 * it: the 108dp adaptive grid's middle 72, square, for the caller to clip to its shape. The name is from before Luna.
 */
val HeraldMark: ImageVector by lazy {
    // The tile: a radial night blue, brightest near the top right where the moon would be.
    val tile = Brush.radialGradient(
        0f to Color(0xFF2A3A66), 0.58f to Color(0xFF0E1426), 1f to Color(0xFF070A14),
        center = Offset(72f * 0.70f, 72f * 0.22f), radius = 75.5f,
    )
    val glow = Brush.radialGradient(0f to LunaMarkGold.copy(alpha = 0.30f), 1f to LunaMarkGold.copy(alpha = 0f), center = Offset(36f, 37f), radius = 30f)
    ImageVector.Builder(name = "HeraldMark", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 72f, viewportHeight = 72f)
        .addPath(addPathNodes("M0,0h72v72h-72z"), fill = tile)
        .addPath(addPathNodes("M6,37a30,30 0,1 0,60 0a30,30 0,1 0,-60 0z"), fill = glow)
        // The crescent fills the middle 68 % of the tile, as on the launcher.
        .addGroup(translationX = 11.25f, translationY = 11.25f, scaleX = 1.03125f, scaleY = 1.03125f)
        .addPath(addPathNodes(LUNA_CRESCENT_PATH), fill = goldNight)
        .addPath(addPathNodes(LUNA_SPARKLE_PATH), fill = SolidColor(Color(0xFFFFF1CF)))
        .clearGroup()
        .build()
}
