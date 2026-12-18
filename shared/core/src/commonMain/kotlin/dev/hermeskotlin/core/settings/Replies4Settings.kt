package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.replyformats.ReplyFormatSpec
import kotlinx.serialization.Serializable

/**
 * Reply rendering, round 4 (replies4), kept together in [AppSettings.replies4]. Everything here changes only how a
 * reply is shown, never its text: sorting a table, pinning a wide table's first column, opening JSON as a tree, and
 * drawing the reply formats the user approved. Evidence cards follow reply-cards' "drawn blocks" switch, and bold
 * next to Chinese punctuation is a plain fix with no switch.
 */
@Serializable
data class Replies4Settings(
    /** A tap on a reply table's column header sorts its rows by that column (view only). */
    val sortableTables: Boolean = true,
    /** A reply table wider than the screen keeps its first column in place while the rest scrolls. */
    val pinFirstColumn: Boolean = true,
    /** A JSON block in a reply gets "Open as tree". */
    val jsonTree: Boolean = true,
    /** Replies with a ```luna-format block of an approved format are drawn as its card; "Design a format…" in a reply's menu. */
    val replyFormats: Boolean = true,
    /** The formats the user approved, each kept for one gateway and profile ([ReplyFormatSpec.key]). */
    val formats: List<ReplyFormatSpec> = emptyList(),
    /** The built-in formats (transit, flights) the user turned off, by id. */
    val disabledBuiltInFormats: List<String> = emptyList(),
)
