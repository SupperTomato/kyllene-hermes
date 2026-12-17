package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*

/*
 * Terminal output in its colours. A command's output reaches the chat with the ANSI escapes the program printed for a
 * terminal; SGR ones (`ESC [ … m`) become colour, weight and underline here, and every other escape (cursor moves,
 * window titles) is dropped, so nothing of them shows as `[0;32m` noise. Copy always takes the plain text.
 */

/** A colour an SGR code names: one of the 256 indexed ones, or a 24-bit one. */
internal sealed interface AnsiColor {
    data class Indexed(val index: Int) : AnsiColor

    data class Rgb(val red: Int, val green: Int, val blue: Int) : AnsiColor
}

internal data class AnsiStyle(
    val foreground: AnsiColor? = null,
    val background: AnsiColor? = null,
    val bold: Boolean = false,
    val dim: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val inverse: Boolean = false,
) {
    val plain: Boolean get() = this == AnsiStyle()
}

/** A stretch of text in one style. */
internal data class AnsiRun(val text: String, val style: AnsiStyle)

private const val ESC = '\u001B'

/** Whether [text] holds an escape at all: most output doesn't, and is drawn as it is. */
internal fun hasAnsi(text: String): Boolean = ESC in text || '\u009B' in text

/** [text] without its escapes, for Copy and for anything that compares the words. */
internal fun stripAnsi(text: String): String =
    if (!hasAnsi(text)) text else parseAnsi(text).joinToString("") { it.text }

/** Splits [text] into styled runs: SGR sequences set the style, every other escape sequence is dropped. */
internal fun parseAnsi(text: String): List<AnsiRun> {
    val runs = mutableListOf<AnsiRun>()
    var style = AnsiStyle()
    val buffer = StringBuilder()
    fun flush() {
        if (buffer.isEmpty()) return
        val last = runs.lastOrNull()
        if (last != null && last.style == style) runs[runs.lastIndex] = last.copy(text = last.text + buffer)
        else runs += AnsiRun(buffer.toString(), style)
        buffer.clear()
    }
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val csiStart = when {
            c == ESC && text.getOrNull(i + 1) == '[' -> i + 2
            c == '\u009B' -> i + 1
            else -> -1
        }
        when {
            csiStart >= 0 -> {
                // Parameters and intermediates, then one final byte in @..~.
                var end = csiStart
                while (end < text.length && text[end] !in '@'..'~') end++
                if (end >= text.length) {
                    i = text.length
                    continue
                }
                if (text[end] == 'm') {
                    flush()
                    style = applySgr(style, text.substring(csiStart, end))
                }
                i = end + 1
            }
            c == ESC && text.getOrNull(i + 1) == ']' -> {
                // OSC (a window title, a hyperlink's target): up to BEL or ESC \.
                var end = i + 2
                while (end < text.length && text[end] != '\u0007' && !(text[end] == ESC && text.getOrNull(end + 1) == '\\')) end++
                i = if (end < text.length && text[end] == ESC) end + 2 else end + 1
            }
            c == ESC -> {
                // A two-character escape (ESC 7, ESC =, ESC ( B…): skip it and its intermediate.
                var end = i + 1
                while (end < text.length && text[end] in ' '..'/') end++
                i = end + 1
            }
            else -> {
                buffer.append(c)
                i++
            }
        }
    }
    flush()
    return runs
}

private fun applySgr(start: AnsiStyle, params: String): AnsiStyle {
    // A private-mode or malformed sequence changes nothing.
    if (params.any { it != ';' && it != ':' && !it.isDigit() }) return start
    val codes = if (params.isEmpty()) listOf(0) else params.split(';', ':').map { it.toIntOrNull() ?: 0 }
    var style = start
    var i = 0
    while (i < codes.size) {
        when (val code = codes[i]) {
            0 -> style = AnsiStyle()
            1 -> style = style.copy(bold = true)
            2 -> style = style.copy(dim = true)
            3 -> style = style.copy(italic = true)
            4 -> style = style.copy(underline = true)
            7 -> style = style.copy(inverse = true)
            21, 22 -> style = style.copy(bold = false, dim = false)
            23 -> style = style.copy(italic = false)
            24 -> style = style.copy(underline = false)
            27 -> style = style.copy(inverse = false)
            in 30..37 -> style = style.copy(foreground = AnsiColor.Indexed(code - 30))
            39 -> style = style.copy(foreground = null)
            in 40..47 -> style = style.copy(background = AnsiColor.Indexed(code - 40))
            49 -> style = style.copy(background = null)
            in 90..97 -> style = style.copy(foreground = AnsiColor.Indexed(code - 90 + 8))
            in 100..107 -> style = style.copy(background = AnsiColor.Indexed(code - 100 + 8))
            38, 48 -> {
                val color = when (codes.getOrNull(i + 1)) {
                    5 -> codes.getOrNull(i + 2)?.takeIf { it in 0..255 }?.let { AnsiColor.Indexed(it) }.also { i += 2 }
                    2 -> {
                        val rgb = (2..4).map { codes.getOrNull(i + it) }
                        i += 4
                        if (rgb.all { it != null && it in 0..255 }) AnsiColor.Rgb(rgb[0]!!, rgb[1]!!, rgb[2]!!) else null
                    }
                    else -> null
                }
                if (color != null) style = if (code == 38) style.copy(foreground = color) else style.copy(background = color)
            }
        }
        i++
    }
    return style
}

/** The 16 base colours, readable on the chat's light or dark surface. */
internal class AnsiPalette(private val base: List<Color>) {
    fun color(color: AnsiColor): Color = when (color) {
        is AnsiColor.Rgb -> Color(color.red, color.green, color.blue)
        is AnsiColor.Indexed -> indexed(color.index)
    }

    private fun indexed(index: Int): Color = when {
        index < 16 -> base[index]
        index < 232 -> {
            val n = index - 16
            fun level(v: Int) = if (v == 0) 0 else 55 + v * 40
            Color(level(n / 36), level(n / 6 % 6), level(n % 6))
        }
        else -> (8 + (index - 232) * 10).let { Color(it, it, it) }
    }

    companion object {
        val Dark = AnsiPalette(
            listOf(
                0xFF3B3F45, 0xFFF0706B, 0xFF7FCB7F, 0xFFE5C07B, 0xFF6FA8F2, 0xFFC792EA, 0xFF56C3D0, 0xFFD0D4DA,
                0xFF6B7078, 0xFFFF8A85, 0xFF98E098, 0xFFF2D58E, 0xFF8DBCFF, 0xFFDDB0F5, 0xFF79D7E2, 0xFFFFFFFF,
            ).map { Color(it) },
        )
        val Light = AnsiPalette(
            listOf(
                0xFF24292F, 0xFFC0392B, 0xFF1F7A35, 0xFF8A6100, 0xFF1F5FBF, 0xFF8338A8, 0xFF0F7A85, 0xFF6E7781,
                0xFF57606A, 0xFFD94A3D, 0xFF2A8F45, 0xFFA37400, 0xFF2F74D6, 0xFF9A4CC0, 0xFF178F9B, 0xFF8C959F,
            ).map { Color(it) },
        )
    }
}

/** [runs] as styled text; plain runs keep the surrounding text style. */
internal fun ansiAnnotated(runs: List<AnsiRun>, palette: AnsiPalette): AnnotatedString = buildAnnotatedString {
    for (run in runs) {
        val style = run.style
        if (style.plain) {
            append(run.text)
            continue
        }
        var fg = style.foreground?.let(palette::color)
        var bg = style.background?.let(palette::color)
        if (style.inverse) {
            val swap = fg
            fg = bg ?: palette.color(AnsiColor.Indexed(0))
            bg = swap ?: palette.color(AnsiColor.Indexed(7))
        }
        if (style.dim) fg = (fg ?: palette.color(AnsiColor.Indexed(8))).copy(alpha = 0.7f)
        withStyle(
            SpanStyle(
                color = fg ?: Color.Unspecified,
                background = bg ?: Color.Unspecified,
                fontWeight = if (style.bold) FontWeight.Bold else null,
                fontStyle = if (style.italic) FontStyle.Italic else null,
                textDecoration = if (style.underline) TextDecoration.Underline else null,
            ),
        ) { append(run.text) }
    }
}

/** [text] in its terminal colours on this theme; plain text, as it was, when it has no escapes. */
@Composable
internal fun rememberAnsiText(text: String): AnnotatedString {
    val palette = if (Theme[colors][background].luminance() < 0.5f) AnsiPalette.Dark else AnsiPalette.Light
    return remember(text, palette) { if (hasAnsi(text)) ansiAnnotated(parseAnsi(text), palette) else AnnotatedString(text) }
}
