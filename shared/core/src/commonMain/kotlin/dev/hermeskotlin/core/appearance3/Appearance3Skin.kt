package dev.hermeskotlin.core.appearance3

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The gateway's active Hermes skin, as `gateway.ready`'s `skin` and every `skin.changed` carry it
 * (tui_gateway/change_watcher.py `skin_payload`): its [name], the colour roles it sets ([colors]), and the overlays a
 * light or a dark surface prefers ([lightColors], [darkColors]; empty when the skin has none).
 */
data class Appearance3GatewaySkin(
    val name: String,
    val colors: Map<String, String>,
    val lightColors: Map<String, String> = emptyMap(),
    val darkColors: Map<String, String> = emptyMap(),
) {
    /** The colour roles for a light or a dark surface: the matching overlay over the base set, as the TUI does. */
    fun rolesFor(dark: Boolean): Map<String, String> = colors + (if (dark) darkColors else lightColors)

    companion object {
        /** The skin in a `skin` payload; null when it is empty (the skin engine failed) or carries no colours. */
        fun parse(payload: JsonElement?): Appearance3GatewaySkin? {
            val obj = payload as? JsonObject ?: return null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            fun roles(key: String): Map<String, String> = (obj[key] as? JsonObject).orEmpty()
                .mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.let { k to it } }
                .toMap()
            val colors = roles("colors")
            if (name.isEmpty() || colors.isEmpty() && roles("light_colors").isEmpty() && roles("dark_colors").isEmpty()) return null
            return Appearance3GatewaySkin(name, colors, roles("light_colors"), roles("dark_colors"))
        }
    }
}

/** How far the app follows the gateway's skin (Settings › Appearance). */
enum class Appearance3SkinMode {
    /** Not at all: the app's own look (the default). */
    Off,

    /** Only its accent, over the app's own grounds (azygoss/hermes-android's `useSkinAccent`). */
    Accent,

    /** Every colour, converted as Hermes Desktop converts a skin. */
    Full,
}

/** The first role of [keys] the skin sets as a usable colour, flattened over [backdrop]. */
private fun Map<String, String>.pick(keys: List<String>, backdrop: Int): Int? =
    keys.firstNotNullOfOrNull { appearance3ParseHex(this[it], backdrop) }

/**
 * The skin as Desktop's theme colours (apps/desktop/src/themes/skin.ts `skinToDesktopTheme`): skins are terminal-first,
 * so the background comes from `background` or `status_bar_bg`, else from the text's lightness; the text from
 * `ui_text`, `banner_text` or `status_bar_text`; the accent from `ui_accent`, `banner_accent` or `banner_title`, made to
 * read at 4.5:1 on the sidebar; every other surface mixed between the two. [dark] picks the skin's overlay; null when
 * the skin has no colours to work from.
 */
fun appearance3SkinColors(skin: Appearance3GatewaySkin, dark: Boolean): Appearance3DesktopColors? {
    val roles = skin.rolesFor(dark)
    if (roles.isEmpty()) return null
    val seededBg = roles.pick(listOf("background", "status_bar_bg"), 0x000000)
    val fgSeed = roles.pick(listOf("ui_text", "banner_text", "status_bar_text"), seededBg ?: 0x000000)
    val background = seededBg ?: if (fgSeed != null && naiveLuminance(fgSeed) > 0.5) 0x141414 else 0xF7F7F8
    val isDark = naiveLuminance(background) < 0.4
    val foreground = fgSeed ?: if (isDark) 0xE6E6E6 else 0x161616
    val accentSeed = roles.pick(listOf("ui_accent", "banner_accent", "banner_title"), background)
        ?: appearance3Mix(foreground, background, 0.55)
    val sidebar = appearance3Mix(background, foreground, if (isDark) 0.02 else 0.012)
    val accent = appearance3EnsureContrast(accentSeed, sidebar, 4.5)
    val border = roles.pick(listOf("ui_border", "banner_border"), background)
        ?: appearance3Mix(background, foreground, if (isDark) 0.16 else 0.14)
    val mutedForeground = roles.pick(listOf("banner_dim", "session_border"), background)
        ?: appearance3Mix(foreground, background, 0.45)
    val destructive = roles.pick(listOf("ui_error"), background) ?: 0xE25563
    return Appearance3DesktopColors(
        background = background,
        foreground = foreground,
        card = appearance3Mix(background, foreground, if (isDark) 0.04 else 0.025),
        muted = appearance3Mix(background, foreground, if (isDark) 0.06 else 0.04),
        mutedForeground = mutedForeground,
        popover = appearance3Mix(background, foreground, if (isDark) 0.08 else 0.05),
        primary = accent,
        primaryForeground = appearance3ReadableInk(accent),
        border = border,
        input = roles.pick(listOf("completion_menu_bg"), background) ?: appearance3Mix(background, foreground, if (isDark) 0.1 else 0.06),
        destructive = destructive,
        sidebarBackground = sidebar,
        userBubble = appearance3Mix(background, accent, if (isDark) 0.18 else 0.12),
        userBubbleBorder = border,
    )
}

/**
 * Every colour of the skin as our tokens, text held at 4.5:1 (Desktop's floor for a normal skin); null without
 * colours. A skin is one look: a dark-only skin draws dark even while the app is light, as on Desktop.
 */
fun appearance3SkinTokens(skin: Appearance3GatewaySkin, dark: Boolean): Map<String, Int>? =
    appearance3SkinColors(skin, dark)?.let { appearance3ClampContrast(appearance3TokensFromDesktop(it), 4.5) }

/** Only the skin's accent (`ui_accent`, `banner_accent` or `banner_title` of the matching overlay), as `0xRRGGBB`. */
fun appearance3SkinAccent(skin: Appearance3GatewaySkin, dark: Boolean): Int? =
    skin.rolesFor(dark).pick(listOf("ui_accent", "banner_accent", "banner_title"), if (dark) 0x0A0A0C else 0xF7F7F9)
