package dev.hermeskotlin.core.look4

import dev.hermeskotlin.core.appearance3.Appearance3DesktopColors
import dev.hermeskotlin.core.appearance3.Appearance3Tokens
import dev.hermeskotlin.core.appearance3.appearance3ClampContrast
import dev.hermeskotlin.core.appearance3.appearance3Contrast
import dev.hermeskotlin.core.appearance3.appearance3EnsureContrast
import dev.hermeskotlin.core.appearance3.appearance3IsDark
import dev.hermeskotlin.core.appearance3.appearance3Mix
import dev.hermeskotlin.core.appearance3.appearance3ParseHex
import dev.hermeskotlin.core.appearance3.appearance3ReadableInk
import dev.hermeskotlin.core.appearance3.appearance3StorePalette
import dev.hermeskotlin.core.appearance3.appearance3TokensFromDesktop
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.appearance3Snapshot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * A theme Hermes sets from a reply: a fenced block (```luna-theme, ```palette or ```theme) holding a name, a
 * background and an accent (and, if it likes, a text colour and a second accent for your bubble), once or per side
 * (`light`, `dark`). The app draws it as a preview card; nothing changes until Apply, and Undo puts the appearance
 * back as it was. Only colours change, never the layout.
 *
 * The derivation is aether's (abundantbeing/aether @639a052, _palette.py, MIT): every colour mixed from a few seeds,
 * then held to a floor: body text 7:1, secondary text 4.5:1, the accent 3:1 on what it marks. Mixed in sRGB here,
 * as the rest of Luna's palettes are, where aether mixes in OKLab.
 */

/** The seeds one side of a theme is grown from, each `0xRRGGBB`. */
data class Look4Seeds(val background: Int, val accent: Int, val foreground: Int? = null, val secondary: Int? = null)

/** A theme from a reply: its [name] and the seeds of its [light] and [dark] sides (one may stand in for the other). */
data class Look4ThemeSpec(val name: String, val light: Look4Seeds?, val dark: Look4Seeds?) {
    init { require(light != null || dark != null) }

    /** The side drawn on a light or a dark scheme: its own, else the other one (a one-look theme shows either way). */
    fun side(dark: Boolean): Look4Seeds = (if (dark) this.dark ?: light else light ?: this.dark)!!

    /** Where the palette editor says it came from. */
    val source: String get() = "$LOOK4_SOURCE_PREFIX$name"
}

/** [Look4ThemeSpec.source]'s start: the palette came from Hermes. */
const val LOOK4_SOURCE_PREFIX = "Hermes · "

/** The fence languages a theme comes in. */
val LOOK4_THEME_FENCES = setOf("luna-theme", "palette", "theme", "hermes-theme")

/**
 * The theme in a fenced block of [language] holding [code], or null when it isn't one (another language, no
 * background or accent, colours that don't parse): such a block stays code. JSON or `key: value` lines.
 */
fun look4ParseThemeFence(language: String?, code: String): Look4ThemeSpec? {
    if (language?.lowercase()?.trim() !in LOOK4_THEME_FENCES) return null
    if (code.length > MAX_FENCE_CHARS) return null
    val text = code.trim()
    val fields: Map<String, Any> = if (text.startsWith("{")) {
        val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        obj.flatten()
    } else {
        lineFields(text)
    }
    fun seeds(prefix: String): Look4Seeds? {
        @Suppress("UNCHECKED_CAST")
        val f = (if (prefix.isEmpty()) fields else fields[prefix] as? Map<String, Any> ?: return null)
        fun color(vararg keys: String): Int? = keys.firstNotNullOfOrNull { key -> (f[key] as? String)?.let(::hex) }
        val background = color("background", "bg", "ground") ?: return null
        val accent = color("accent", "primary") ?: return null
        return Look4Seeds(background, accent, color("foreground", "text", "fg", "ink"), color("secondary", "bubble"))
    }
    val top = seeds("")
    val light = seeds("light") ?: top?.takeIf { !appearance3IsDark(it.background) }
    val dark = seeds("dark") ?: top?.takeIf { appearance3IsDark(it.background) }
    if (light == null && dark == null) return null
    val name = (fields["name"] as? String)?.trim()?.take(MAX_NAME)?.ifBlank { null } ?: "Hermes"
    return Look4ThemeSpec(name, light, dark)
}

/** `#RRGGBB` or `#RGB` (the `#` optional), opaque; null otherwise. */
private fun hex(value: String): Int? {
    val v = value.trim().removePrefix("#")
    if (v.length != 6 && v.length != 3 || v.any { it.lowercaseChar() !in "0123456789abcdef" }) return null
    return appearance3ParseHex("#$v")
}

private fun JsonObject.flatten(): Map<String, Any> = mapNotNull { (k, v) ->
    when (v) {
        is JsonPrimitive -> v.contentOrNull?.let { k.lowercase() to it }
        is JsonObject -> k.lowercase() to v.flatten()
        else -> null
    }
}.toMap()

/** `key: value` lines; `light.accent: …` or an indented block under `light:` give a side's keys. */
private fun lineFields(text: String): Map<String, Any> {
    val out = mutableMapOf<String, Any>()
    var section: MutableMap<String, Any>? = null
    for (raw in text.lines()) {
        if (raw.isBlank() || raw.trimStart().startsWith("#") && ':' !in raw && '=' !in raw) continue
        val i = raw.indexOfFirst { it == ':' || it == '=' }
        if (i <= 0) continue
        val key = raw.substring(0, i).trim().lowercase().trim('"', '\'')
        val value = raw.substring(i + 1).trim().trim('"', '\'', ',')
        val indented = raw.first().isWhitespace()
        when {
            value.isEmpty() && key in SIDES -> section = mutableMapOf<String, Any>().also { out[key] = it }
            '.' in key && key.substringBefore('.') in SIDES -> {
                @Suppress("UNCHECKED_CAST")
                val sideKey = key.substringBefore('.')
                val side = out[sideKey] as? MutableMap<String, Any> ?: mutableMapOf<String, Any>().also { out[sideKey] = it }
                side[key.substringAfter('.')] = value
            }
            indented && section != null -> section[key] = value
            else -> {
                section = null
                out[key] = value
            }
        }
    }
    return out
}

private val SIDES = setOf("light", "dark")

// aether's floors.
private const val TEXT_FLOOR = 7.0
private const val SECONDARY_FLOOR = 4.5
private const val ACCENT_FLOOR = 3.0
private const val INK_DARK = 0xF4F2EC
private const val INK_LIGHT = 0x16161A

/**
 * The whole palette one side's [seeds] grow (aether's `derive`): which side it is follows the background. A mid-tone
 * background that carries no readable text is moved darker or lighter first.
 */
fun look4DeriveColors(seeds: Look4Seeds): Appearance3DesktopColors {
    val bg = settleBackground(seeds.background, seeds.foreground)
    val dark = appearance3IsDark(bg)
    val ink = if (dark) INK_DARK else INK_LIGHT
    val fg = appearance3EnsureContrast(seeds.foreground ?: appearance3Mix(ink, seeds.accent, 0.06), bg, TEXT_FLOOR, 0.05)
    val sidebar = appearance3Mix(bg, if (dark) 0x000000 else 0xFFFFFF, if (dark) 0.18 else 0.35)
    val card = appearance3Mix(bg, fg, if (dark) 0.05 else 0.03)
    val popover = appearance3Mix(bg, fg, if (dark) 0.08 else 0.02)
    val muted = appearance3Mix(bg, fg, 0.09)
    var mutedFg = appearance3EnsureContrast(appearance3Mix(fg, bg, 0.36), bg, SECONDARY_FLOOR, 0.05)
    mutedFg = appearance3EnsureContrast(mutedFg, muted, SECONDARY_FLOOR, 0.05)
    val primary = appearance3EnsureContrast(appearance3EnsureContrast(seeds.accent, bg, ACCENT_FLOOR, 0.05), sidebar, ACCENT_FLOOR, 0.05)
    val second = seeds.secondary ?: primary
    val border = appearance3Mix(bg, fg, if (dark) 0.15 else 0.13)
    var bubble = appearance3Mix(bg, second, if (dark) 0.20 else 0.12)
    if (appearance3Contrast(fg, bubble) < TEXT_FLOOR) bubble = appearance3Mix(bg, second, if (dark) 0.12 else 0.07)
    val destructive = appearance3EnsureContrast(if (dark) 0xF85149 else 0xCF222E, bg, SECONDARY_FLOOR, 0.05)
    return Appearance3DesktopColors(
        background = bg,
        foreground = fg,
        card = card,
        muted = muted,
        mutedForeground = mutedFg,
        popover = popover,
        primary = primary,
        primaryForeground = appearance3ReadableInk(primary),
        border = border,
        input = appearance3Mix(bg, fg, if (dark) 0.20 else 0.17),
        destructive = destructive,
        sidebarBackground = sidebar,
        userBubble = bubble,
        userBubbleBorder = appearance3Mix(bg, second, if (dark) 0.36 else 0.26),
    )
}

/** aether's `_settle_background`: room for body text above the floor, or moved away from the middle, hue kept. */
private fun settleBackground(bg: Int, foreground: Int?): Int {
    val dark = appearance3IsDark(bg)
    val ink = if (dark) INK_DARK else INK_LIGHT
    if (appearance3Contrast(ink, bg) >= TEXT_FLOOR + 1.5) return bg
    if (foreground != null && appearance3Contrast(foreground, bg) >= TEXT_FLOOR + 0.5) return bg
    val toward = if (dark) 0x000000 else 0xFFFFFF
    var t = 0.0
    while (t < 1.0) {
        t += 0.04
        val moved = appearance3Mix(bg, toward, t.coerceAtMost(1.0))
        if (appearance3Contrast(ink, moved) >= TEXT_FLOOR + 1.5) return moved
    }
    return toward
}

/** [spec]'s side as the palette editor stores it (token → `#RRGGBB`), text held at 4.5:1 on every ground. */
fun look4StoredPalette(spec: Look4ThemeSpec, dark: Boolean): Map<String, String> =
    appearance3StorePalette(appearance3ClampContrast(appearance3TokensFromDesktop(look4DeriveColors(spec.side(dark))), 4.5))

/** The colours a preview card shows for one side: background, surface, text, muted text, accent, on-accent, bubble. */
fun look4PreviewColors(spec: Look4ThemeSpec, dark: Boolean): Map<String, Int> {
    val all = appearance3ClampContrast(appearance3TokensFromDesktop(look4DeriveColors(spec.side(dark))), 4.5)
    val t = Appearance3Tokens
    return listOf(t.BACKGROUND, t.SURFACE, t.SURFACE_2, t.TEXT, t.TEXT_TERTIARY, t.ACCENT, t.ON_ACCENT, t.ACCENT_TEXT, t.USER_BUBBLE, t.ON_USER_BUBBLE, t.STROKE)
        .associateWith { all.getValue(it) }
}

/** Whether [spec] is the palette the app shows now (it was applied and nothing has replaced it). */
fun AppSettings.showsLook4Theme(spec: Look4ThemeSpec): Boolean =
    appearance3.customPalette && appearance3.highContrast.isEmpty() && appearance3.paletteSource == spec.source &&
        appearance3.paletteLight == look4StoredPalette(spec, dark = false) && appearance3.paletteDark == look4StoredPalette(spec, dark = true)

/**
 * [spec] put on: the palette editor's colours become its, for both sides, with the appearance as it was kept for Undo
 *. High contrast is let go, as
 * it would hide the palette; the typeface, text size, accent setting and layout stay.
 */
fun AppSettings.withLook4Theme(spec: Look4ThemeSpec): AppSettings {
    if (eInk4.enabled || showsLook4Theme(spec)) return this
    val keep = appearance3Snapshot(LOOK4_UNDO_ID, "")
    return copy(
        appearance3 = appearance3.copy(
            customPalette = true,
            paletteLight = look4StoredPalette(spec, dark = false),
            paletteDark = look4StoredPalette(spec, dark = true),
            paletteSource = spec.source,
            highContrast = "",
        ),
        look4 = look4.copy(undo = keep),
    )
}

/** The appearance before Hermes's theme, back; null when there's nothing to undo. */
fun AppSettings.undoLook4Theme(): AppSettings? {
    val saved = look4.undo ?: return null
    return copy(
        appearance3 = appearance3.copy(
            customPalette = saved.customPalette,
            paletteLight = saved.paletteLight,
            paletteDark = saved.paletteDark,
            paletteSource = saved.paletteSource,
            highContrast = saved.highContrast,
        ),
        look4 = look4.copy(undo = null),
    )
}

private const val LOOK4_UNDO_ID = "look4-undo"
private const val MAX_FENCE_CHARS = 4_000
private const val MAX_NAME = 40
