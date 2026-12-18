package dev.hermeskotlin.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.ThemeToken

/** Luna's Moonlight at night: the dark side of the default look ([DarkStyle.Moonlight]). */
val MoonlightNight = ColorScheme("moonlight_night")

/** Luna's Moonlight at dawn: the light side of the default look, for whoever picked Moonlight as the dark style. */
val MoonlightDawn = ColorScheme("moonlight_dawn")

/**
 * Moonlight's own colours, from the design's tokens (luna-moonlight.html, `body[data-mode=night]` and `[dawn]`). Glass is
 * translucent white over the sky at Night and near-opaque white over warm paper at Dawn; text is cool white or ink.
 * Kept apart from HermesTheme.kt, which loads the fonts, so tests can read the colours without Android resources.
 */
internal object Moonlight {
    val NightGround = Color(0xFF060912)
    val NightSkyTop = Color(0xFF0D1324)
    val NightSkyMid = Color(0xFF090D19)
    val NightText = Color(0xFFEEF1F8)
    val NightText2 = Color(0xFFAAB3C8)
    // The design's #8791AB, a hair lighter so it keeps 4.5:1 on the brightest glass at the top of the sky (LunaContrastTest).
    val NightText3 = Color(0xFF8B95AF)
    val NightSheet = Color(0xE60D111E)
    val NightNav = Color(0xBD0F1422)
    val NightSidebar = Color(0xFF0D111E)
    val NightDanger = Color(0xFFFF9494)
    val NightSuccess = Color(0xFF7BD8A4)
    val NightWarning = Color(0xFFF3C27E)

    val DawnGround = Color(0xFFF7F2EA)
    val DawnSkyTop = Color(0xFFFCF6EE)
    val DawnSkyMid = Color(0xFFF7F1E7)
    // The design's `--fade-to`: Dawn's sky settles a shade deeper than its paper ground.
    val DawnSkyBottom = Color(0xFFF3ECE1)
    val DawnInk = Color(0xFF281E0C)
    val DawnLine = Color(0xFF3C280C)
    val DawnText = Color(0xFF151822)
    val DawnText2 = Color(0xFF434958)
    val DawnText3 = Color(0xFF575D6B)
    val DawnSheet = Color(0xF7FCF9F4)
    val DawnNav = Color(0xE0FFFFFF)
    val DawnSidebar = Color(0xFFFEFDFC)
    val DawnDanger = Color(0xFFC4403D)
    // The design's #2E9E62 and #B7791F, a step deeper so they show at 3:1 on Dawn's darkest glass (LunaContrastTest).
    val DawnSuccess = Color(0xFF268A56)
    val DawnWarning = Color(0xFFA66B14)

    /**
     * The moon's own gold light in the sky, whatever the accent: it is the moon's, not the app's. The design's gold
     * (#F2CE86) mixed over the navy sky reads grey; a slightly warmer gold at the same strength reads as warm light.
     */
    val NightMoonglow = Color(0xFFFFC978).copy(alpha = 0.2f)
    val DawnMoonglow = Color(0xFFFFB470).copy(alpha = 0.32f)
}

/** The seven category tints, the same in every scheme (TintedIcon mixes them per mode). */
internal val LunaTints: Map<ThemeToken<Color>, Color> = mapOf(
    tintPeriwinkle to Color(0xFF9DB4FF),
    tintLilac to Color(0xFFC6A8FF),
    tintMint to Color(0xFF82DCC6),
    tintRose to Color(0xFFF2A7C3),
    tintAmber to Color(0xFFF3C27E),
    tintSky to Color(0xFF8FD3F5),
    tintSilver to Color(0xFFB8C2D6),
)

/** Moonlight's Night colours in the accent [a] (its [AccentPalette.night] side). Every colour token is set. */
internal fun moonlightNightColors(a: AccentColors): Map<ThemeToken<Color>, Color> = mapOf(
    background to Moonlight.NightGround,
    surface to Color.White.copy(alpha = 0.045f),
    surface2 to Color.White.copy(alpha = 0.07f),
    surface3 to Color.White.copy(alpha = 0.10f),
    well to Color.Black.copy(alpha = 0.30f),
    // A segmented control's pick: the accent's tint, with its hairline drawn by the control.
    thumb to a.soft,
    surfaceElevated to Moonlight.NightSheet,
    input to Color.White.copy(alpha = 0.07f),
    // The drawer covers the chat on a phone, so it is the nav glass already laid over the ground: opaque.
    sidebar to Moonlight.NightSidebar,
    userBubble to a.bubble,
    userBubbleStroke to a.bubbleStroke,
    onUserBubble to a.onBubble,
    text to Moonlight.NightText,
    textSecondary to Moonlight.NightText2,
    textTertiary to Moonlight.NightText3,
    textMuted to Moonlight.NightText3,
    accent to a.accent,
    onAccent to a.onAccent,
    accentText to a.text,
    accentSoft to a.soft,
    inverse to Moonlight.NightText,
    onInverse to Moonlight.NightGround,
    stroke to Color.White.copy(alpha = 0.075f),
    strokeStrong to Color.White.copy(alpha = 0.15f),
    danger to Moonlight.NightDanger,
    success to Moonlight.NightSuccess,
    warning to Moonlight.NightWarning,
    dangerSoft to Moonlight.NightDanger.copy(alpha = 0.14f),
    successSoft to Moonlight.NightSuccess.copy(alpha = 0.13f),
    warningSoft to Moonlight.NightWarning.copy(alpha = 0.13f),
    accentHigh to a.high,
    accentLow to a.low,
    accentStroke to a.stroke,
    accentGlow to a.glow,
    navGlass to Moonlight.NightNav,
    scrim to Color(0x9402040A),
    moonShade to Color(0xD1090D1B),
    highlight to Color.White.copy(alpha = 0.07f),
    cardShadow to Color.Transparent,
    lift to Color.Black.copy(alpha = 0.42f),
    skyTop to Moonlight.NightSkyTop,
    skyMid to Moonlight.NightSkyMid,
    skyBottom to Moonlight.NightGround,
    skyGlow to Moonlight.NightMoonglow,
    skyWash to Color(0xFF7888FF).copy(alpha = 0.17f),
    skyWash2 to Color(0xFF60D2BE).copy(alpha = 0.07f),
    switchTrackOff to Color.White.copy(alpha = 0.18f),
    switchThumbOff to Color(0xFFC9D0DE),
    switchThumbOn to Color(0xFFFFF8E6),
) + LunaTints

/** Moonlight's Dawn colours in the accent [a] (its [AccentPalette.dawn] side). Every colour token is set. */
internal fun moonlightDawnColors(a: AccentColors): Map<ThemeToken<Color>, Color> = mapOf(
    background to Moonlight.DawnGround,
    surface to Color.White.copy(alpha = 0.8f),
    surface2 to Color.White,
    surface3 to Moonlight.DawnInk.copy(alpha = 0.07f),
    well to Moonlight.DawnInk.copy(alpha = 0.05f),
    thumb to Color.White,
    surfaceElevated to Moonlight.DawnSheet,
    input to Color.White,
    sidebar to Moonlight.DawnSidebar,
    userBubble to a.bubble,
    userBubbleStroke to a.bubbleStroke,
    onUserBubble to a.onBubble,
    text to Moonlight.DawnText,
    textSecondary to Moonlight.DawnText2,
    textTertiary to Moonlight.DawnText3,
    textMuted to Moonlight.DawnText3,
    accent to a.accent,
    onAccent to a.onAccent,
    accentText to a.text,
    accentSoft to a.soft,
    inverse to Moonlight.DawnText,
    onInverse to Moonlight.DawnGround,
    stroke to Moonlight.DawnLine.copy(alpha = 0.13f),
    strokeStrong to Moonlight.DawnLine.copy(alpha = 0.22f),
    danger to Moonlight.DawnDanger,
    success to Moonlight.DawnSuccess,
    warning to Moonlight.DawnWarning,
    dangerSoft to Moonlight.DawnDanger.copy(alpha = 0.10f),
    successSoft to Moonlight.DawnSuccess.copy(alpha = 0.10f),
    warningSoft to Moonlight.DawnWarning.copy(alpha = 0.10f),
    accentHigh to a.high,
    accentLow to a.low,
    accentStroke to a.stroke,
    accentGlow to a.glow,
    navGlass to Moonlight.DawnNav,
    // Dawn's veil frosts what's behind a sheet; it never dims it brown.
    scrim to Color(0x9EF4EEE4),
    moonShade to Color(0xB8262C46),
    highlight to Color.Transparent,
    cardShadow to Color(0xFF503810).copy(alpha = 0.11f),
    lift to Color(0xFF463214).copy(alpha = 0.18f),
    skyTop to Moonlight.DawnSkyTop,
    skyMid to Moonlight.DawnSkyMid,
    skyBottom to Moonlight.DawnSkyBottom,
    skyGlow to Moonlight.DawnMoonglow,
    skyWash to Color(0xFF9C92FF).copy(alpha = 0.19f),
    skyWash2 to Color.Transparent,
    switchTrackOff to Moonlight.DawnInk.copy(alpha = 0.18f),
    switchThumbOff to Color.White,
    switchThumbOn to Color.White,
) + LunaTints

/**
 * The Luna tokens an older scheme (graphite, light, pure black, the editor styles) doesn't set, worked out from its
 * own colours so it keeps its look: no sky, no glass highlight, the old scrim, a switch in its accent. [dark] says
 * which side the scheme is.
 */
internal fun withLunaExtras(base: Map<ThemeToken<Color>, Color>, dark: Boolean): Map<ThemeToken<Color>, Color> {
    val fill = base.getValue(accent)
    val ground = base.getValue(background)
    return base + mapOf(
        accentHigh to lerp(fill, Color.White, 0.55f),
        accentLow to lerp(fill, Color.Black, 0.22f),
        accentStroke to fill.copy(alpha = 0.34f),
        accentGlow to fill.copy(alpha = 0.35f),
        navGlass to base.getValue(surfaceElevated),
        scrim to Color.Black.copy(alpha = 0.45f),
        moonShade to if (dark) Color(0xD1090D1B) else Color(0xB8262C46),
        highlight to Color.Transparent,
        cardShadow to Color.Transparent,
        lift to Color.Black.copy(alpha = if (dark) 0.4f else 0.16f),
        skyTop to ground,
        skyMid to ground,
        skyBottom to ground,
        skyGlow to Color.Transparent,
        skyWash to Color.Transparent,
        skyWash2 to Color.Transparent,
        switchTrackOff to base.getValue(surface3).compositeOver(ground),
        switchThumbOff to base.getValue(textTertiary),
        switchThumbOn to base.getValue(onAccent),
    ) + LunaTints
}

/**
 * This colour at [fraction] of its own opacity. Use it rather than `copy(alpha = x)` on a theme colour: Luna's glass
 * tokens are already translucent (white at 4.5 % at Night), and setting their alpha outright turns them solid.
 */
fun Color.fade(fraction: Float): Color = copy(alpha = alpha * fraction)
