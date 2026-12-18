package dev.hermeskotlin.designsystem.components

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What a reply's table may do beyond showing its cells (round 4, replies4): sort by a column on a tap of its header,
 * and keep its first column in place while a wide table scrolls. Both change only the view: the reply's text, a copy
 * of the table and what's read aloud keep the order it was written in. Off here, so a table drawn without the app
 * (previews, pictures) stays as it was; the app provides them from its settings.
 */
@Immutable
data class ReplyTableOptions(
    val sortable: Boolean = false,
    val pinFirstColumn: Boolean = false,
    val words: ReplyTableWords = ReplyTableWords(),
)

/** The words a table says itself; the app provides them in its language. `%1$s` is the column's header. */
@Immutable
data class ReplyTableWords(
    val sortBy: String = "Sort by %1\$s",
    val ascending: String = "Sorted ascending",
    val descending: String = "Sorted descending",
    /** The chip beside Copy table while the sorted column is out of sight; `%1$s` is its header. */
    val sortedBy: String = "Sorted by %1\$s",
    /** What a tap on that chip does, for TalkBack. */
    val clearSort: String = "Clear sort",
)

val LocalReplyTableOptions = staticCompositionLocalOf { ReplyTableOptions() }

/** A table sorted by [column], ascending or [descending]. */
@Immutable
data class ReplyTableSortOrder(val column: Int, val descending: Boolean) {
    /** The next order a tap on [tapped]'s header gives: ascending, then descending, then the reply's own (null). */
    companion object {
        fun next(current: ReplyTableSortOrder?, tapped: Int): ReplyTableSortOrder? = when {
            current == null || current.column != tapped -> ReplyTableSortOrder(tapped, descending = false)
            !current.descending -> ReplyTableSortOrder(tapped, descending = true)
            else -> null
        }
    }
}

/** Sorting a table's body rows by the text of one column, numbers as numbers, without recursion or regex loops. */
object ReplyTableSorting {
    /**
     * The order to show [body]'s rows in (indices into it) for [order]: numbers by value when every filled cell of
     * the column is one, otherwise text in natural order (`Item 2` before `Item 10`), ties kept as written; empty
     * cells (and `—`, `n/a`) last either way.
     */
    fun order(body: List<List<String>>, order: ReplyTableSortOrder): List<Int> {
        val cells = body.map { plain(it.getOrElse(order.column) { "" }) }
        val filled = cells.filterNot(::isBlankCell)
        val numbers = cells.map { if (isBlankCell(it)) null else numberOf(it) }
        val numeric = filled.isNotEmpty() && cells.indices.all { isBlankCell(cells[it]) || numbers[it] != null }
        val comparator = Comparator<Int> { a, b ->
            val byValue = if (numeric) compareValues(numbers[a], numbers[b]) else 0
            if (byValue != 0) byValue else naturalCompare(cells[a], cells[b])
        }
        val withText = body.indices.filterNot { isBlankCell(cells[it]) }
        val blanks = body.indices.filter { isBlankCell(cells[it]) }
        val sorted = withText.sortedWith(if (order.descending) comparator.reversed() else comparator)
        return sorted + blanks
    }

    /** A cell as plain text: its emphasis, code ticks and link addresses taken off. */
    fun plain(cell: String): String {
        val out = StringBuilder(cell.length)
        var i = 0
        while (i < cell.length) {
            val c = cell[i]
            when {
                c == '\\' && i + 1 < cell.length -> { out.append(cell[i + 1]); i += 2 }
                c == '*' || c == '`' || c == '~' -> i++
                c == ']' && i + 1 < cell.length && cell[i + 1] == '(' -> {
                    // `[text](address)`: keep the text, skip the address.
                    val close = cell.indexOf(')', i + 2)
                    i = if (close < 0) i + 1 else close + 1
                }
                c == '[' -> i++
                else -> { out.append(c); i++ }
            }
        }
        return out.toString().replace(ReplyCjkEmphasis.ZERO_WIDTH_SPACE.toString(), "").trim()
    }

    fun isBlankCell(cell: String): Boolean {
        val t = cell.trim()
        return t.isEmpty() || t == "—" || t == "–" || t == "-" || t.equals("n/a", ignoreCase = true) || t == "N/A"
    }

    /**
     * The number a cell starts with: an optional sign or currency mark, digits with thousands commas and a decimal
     * point, then `k`, `M` or `B` for thousands, millions or billions; a unit or `%` after it is allowed. Dates
     * (`2026-12-18`) aren't numbers: they sort as text, which keeps them in order. Null when it isn't one.
     */
    fun numberOf(cell: String): Double? {
        val t = cell.trim()
        if (t.isEmpty() || t.length > 60) return null
        if (looksLikeDate(t)) return null
        var i = 0
        var negative = false
        // Up to three leading marks: a sign, a currency symbol, a space.
        while (i < t.length && i < 3 && !t[i].isDigit()) {
            val c = t[i]
            when {
                c == '-' || c == '−' -> negative = true
                c == '+' || c.isWhitespace() || c == '~' || c == '≈' || c == '<' || c == '>' -> Unit
                c.isLetter() || c == '.' -> return null
                c.category == CharCategory.CURRENCY_SYMBOL -> Unit
                else -> return null
            }
            i++
        }
        if (i >= t.length || !t[i].isDigit()) return null
        val digits = StringBuilder()
        var seenPoint = false
        while (i < t.length) {
            val c = t[i]
            when {
                c.isDigit() -> digits.append(c)
                c == ',' && !seenPoint && i + 1 < t.length && t[i + 1].isDigit() -> Unit
                c == '.' && !seenPoint && i + 1 < t.length && t[i + 1].isDigit() -> { seenPoint = true; digits.append('.') }
                else -> break
            }
            i++
        }
        var value = digits.toString().toDoubleOrNull() ?: return null
        val rest = t.substring(i).trimStart()
        val next = rest.getOrNull(1)
        val wordEnds = next == null || !next.isLetter()
        when {
            rest.startsWith("k") && wordEnds || rest.startsWith("K") && wordEnds -> value *= 1e3
            rest.startsWith("M") && wordEnds -> value *= 1e6
            (rest.startsWith("B") && wordEnds) || rest.startsWith("bn") -> value *= 1e9
        }
        return if (negative) -value else value
    }

    private fun looksLikeDate(t: String): Boolean =
        t.length >= 8 && t[0].isDigit() && t[1].isDigit() && t[2].isDigit() && t[3].isDigit() && (t[4] == '-' || t[4] == '/') && t[5].isDigit()

    /** Text compared case-insensitively, runs of digits by their value. */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        val left = (a.length - i) - (b.length - j)
        return if (left != 0) left else a.compareTo(b)
    }
}
