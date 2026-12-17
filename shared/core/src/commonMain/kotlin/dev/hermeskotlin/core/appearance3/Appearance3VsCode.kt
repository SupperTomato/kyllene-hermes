package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.network.HermesJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Turning a VS Code colour theme into the app's colours, as Hermes Desktop's importer does
 * (apps/desktop/src/themes/vscode.ts, MIT, Nous Research): of the hundreds of workbench keys a theme sets, about six
 * carry its look (background, foreground, accent, a raised surface, the sidebar, errors); the rest is mixed from them.
 * Only the colours are read. Syntax colours (`tokenColors`) aren't used: code blocks keep the app's own.
 */

/** One colour theme read from a VS Code theme file: its [name], whether it is [dark], and its workbench [colors]. */
data class Appearance3VsCodeTheme(val name: String, val dark: Boolean?, val colors: Map<String, String>)

/**
 * A theme file's text: VS Code writes them as JSONC (comments and trailing commas), so those are taken out first,
 * outside strings only. Null when it isn't a theme with a `colors` map.
 */
fun appearance3ParseVsCodeTheme(text: String, fallbackName: String = "VS Code theme", uiTheme: String? = null): Appearance3VsCodeTheme? {
    val obj = runCatching { HermesJson.parseToJsonElement(appearance3StripJsonc(text)) as? JsonObject }.getOrNull() ?: return null
    val colors = (obj["colors"] as? JsonObject)?.mapNotNull { (k, v) ->
        (v as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.let { k to it }
    }?.toMap() ?: return null
    val type = ((obj["type"] as? JsonPrimitive)?.contentOrNull ?: uiTheme)?.lowercase()
    val dark = when {
        type == null -> null
        "light" in type -> false
        type == "vs" -> false
        "dark" in type || type == "hc" || type == "vs-dark" || type == "hc-black" -> true
        else -> null
    }
    val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
    return Appearance3VsCodeTheme(name, dark, colors)
}

/** [text] without `//` and block comments and without commas before a closing bracket, strings left alone. */
fun appearance3StripJsonc(text: String): String = dropTrailingCommas(dropComments(text))

/** Copies [text], calling [outside] for each character outside a string (it returns how many it consumed, 0 to copy it). */
private inline fun scanJson(text: String, outside: (Int, StringBuilder) -> Int): String {
    val out = StringBuilder(text.length)
    var i = 0
    var inString = false
    while (i < text.length) {
        val c = text[i]
        if (inString) {
            out.append(c)
            if (c == '\\' && i + 1 < text.length) {
                out.append(text[i + 1])
                i += 2
                continue
            }
            if (c == '"') inString = false
            i++
            continue
        }
        if (c == '"') {
            inString = true
            out.append(c)
            i++
            continue
        }
        val used = outside(i, out)
        if (used > 0) i += used else { out.append(c); i++ }
    }
    return out.toString()
}

private fun dropComments(text: String): String = scanJson(text) { i, _ ->
    when {
        text[i] == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
            val end = text.indexOf('\n', i)
            (if (end < 0) text.length else end) - i
        }
        text[i] == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
            val end = text.indexOf("*/", i + 2)
            (if (end < 0) text.length else end + 2) - i
        }
        else -> 0
    }
}

private fun dropTrailingCommas(text: String): String = scanJson(text) { i, _ ->
    if (text[i] != ',') return@scanJson 0
    var j = i + 1
    while (j < text.length && text[j].isWhitespace()) j++
    if (j < text.length && (text[j] == '}' || text[j] == ']')) 1 else 0
}

/** The first of [keys] the theme sets as a usable colour, flattened over [backdrop]. */
private fun Map<String, String>.take(keys: List<String>, backdrop: Int): Int? =
    keys.firstNotNullOfOrNull { appearance3ParseHex(this[it], backdrop) }

/** The theme as Desktop's colours (vscode.ts `convertVscodeColorTheme`). */
fun appearance3VsCodeColors(theme: Appearance3VsCodeTheme): Appearance3DesktopColors {
    val c = theme.colors
    val seededBg = c.take(listOf("editor.background", "editorPane.background", "editorGroup.background"), 0x000000)
    val dark = theme.dark ?: (naiveLuminance(seededBg ?: 0x1E1E1E) < 0.4)
    val background = seededBg ?: if (dark) 0x1E1E1E else 0xFFFFFF
    val foreground = c.take(listOf("editor.foreground", "foreground"), background) ?: if (dark) 0xD4D4D4 else 0x1F1F1F
    val accentSource = c.take(
        listOf(
            "button.background", "textLink.activeForeground", "textLink.foreground", "activityBarBadge.background",
            "badge.background", "progressBar.background", "pickerGroup.foreground", "list.highlightForeground",
            "editorLink.activeForeground", "focusBorder", "tab.activeBorder", "statusBarItem.remoteBackground",
        ),
        background,
    ) ?: appearance3Mix(foreground, background, 0.55)
    val elevated = c.take(
        listOf("editorWidget.background", "dropdown.background", "menu.background", "quickInput.background", "editorSuggestWidget.background"),
        background,
    ) ?: appearance3Mix(background, foreground, if (dark) 0.08 else 0.05)
    val card = c.take(listOf("sideBarSectionHeader.background", "tab.inactiveBackground", "editorGroupHeader.tabsBackground"), background)
        ?: appearance3Mix(background, foreground, if (dark) 0.04 else 0.025)
    val sidebar = c.take(listOf("sideBar.background", "activityBar.background"), background)
        ?: appearance3Mix(background, foreground, if (dark) 0.02 else 0.012)
    val accent = appearance3EnsureContrast(accentSource, sidebar, 4.5)
    val border = c.take(listOf("panel.border", "editorGroup.border", "sideBar.border", "contrastBorder", "widget.border", "input.border"), background)
        ?: appearance3Mix(background, foreground, if (dark) 0.16 else 0.14)
    val input = c.take(listOf("input.background", "dropdown.background", "quickInput.background"), background)
        ?: appearance3Mix(background, foreground, if (dark) 0.1 else 0.06)
    val mutedForeground = c.take(
        listOf("descriptionForeground", "editorLineNumber.foreground", "tab.inactiveForeground", "disabledForeground"),
        background,
    ) ?: appearance3Mix(foreground, background, 0.45)
    val destructive = c.take(
        listOf("editorError.foreground", "errorForeground", "editorOverviewRuler.errorForeground", "notificationsErrorIcon.foreground"),
        background,
    ) ?: 0xE25563
    return Appearance3DesktopColors(
        background = background,
        foreground = foreground,
        card = card,
        muted = appearance3Mix(background, foreground, if (dark) 0.06 else 0.04),
        mutedForeground = mutedForeground,
        popover = elevated,
        primary = accent,
        primaryForeground = appearance3ReadableInk(accent),
        border = border,
        input = input,
        destructive = destructive,
        sidebarBackground = sidebar,
        userBubble = appearance3Mix(card, accent, if (dark) 0.18 else 0.12),
        userBubbleBorder = border,
    )
}

/** The theme as a palette to store in the palette editor, text held at 4.5:1 as for any imported theme. */
fun appearance3VsCodePalette(theme: Appearance3VsCodeTheme): Map<String, String> =
    appearance3StorePalette(appearance3ClampContrast(appearance3TokensFromDesktop(appearance3VsCodeColors(theme)), 4.5))

/** Whether the theme draws dark, by its own word or else its background. */
fun appearance3VsCodeIsDark(theme: Appearance3VsCodeTheme): Boolean = appearance3IsDark(appearance3VsCodeColors(theme).background)
