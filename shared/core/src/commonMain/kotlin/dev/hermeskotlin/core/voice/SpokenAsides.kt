package dev.hermeskotlin.core.voice

/**
 * What a reply writes but nobody should hear: a persona's narrated actions in single asterisks or underscores
 * (`*sets down the cup*`, `_sighs_`), Hermes's delivery directives in double brackets (`[[audio_as_voice]]`), and mood
 * tags (`[MOOD:happy]`). The chat still shows them; only what's spoken leaves them out.
 *
 * An action is a span opened by a single `*` or `_` at the start of a word and closed by the same marker at the end of
 * one, on one line. Bold (`**…**`), a multiplication (`2 * 3`, `4*5`) and snake_case aren't. A short span in the middle
 * of a sentence is emphasis (`this is *really* good`) and keeps its words; one of [ACTION_MIN_WORDS] words or more, or
 * one that opens a line or a sentence (`*smiles* Sure.`), is an action and goes.
 *
 * [complete] false: the text is a reply still being written, and what could still become one of these (an opened
 * marker not yet closed, a trailing `[[` or `[MOOD`) is held back, so the voice never says the start of an action
 * that is only closed later. Held text is released as it is once it can't be one: a newline or [MAX_HELD] characters
 * without a close. What comes out for a longer prefix of the same reply always starts with what came out before.
 */
fun withoutSpokenAsides(text: String, complete: Boolean = true): String {
    val tagged = stripTags(text, complete)
    return withoutActions(tagged, complete)
}

/** The mood tags and delivery directives out, with a trailing tag that may not be finished yet held back. */
private fun stripTags(text: String, complete: Boolean): String {
    var out = text.replace(DELIVERY_TAG, "").replace(MOOD_TAG_ANY, "")
    if (!complete) {
        // `[[audio_as_voice` or `[MOOD:ha` arriving a piece at a time: held until it closes or can't be one.
        for (open in listOf(out.lastIndexOf("[["), out.lastIndexOf('[')).filter { it >= 0 }.distinct()) {
            val tail = out.substring(open)
            if (tail.length <= MAX_TAG && (PARTIAL_DELIVERY.matches(tail) || PARTIAL_MOOD.matches(tail))) {
                out = out.substring(0, open)
                break
            }
        }
    }
    return out
}

private fun withoutActions(text: String, complete: Boolean): String {
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        // Inline code is said as it is: an underscore in `my_var` opens nothing.
        if (c == '`') {
            val end = text.indexOf('`', i + 1)
            if (end < 0) {
                out.append(text, i, text.length)
                break
            }
            out.append(text, i, end + 1)
            i = end + 1
            continue
        }
        if (c != '*' && c != '_') {
            out.append(c)
            i++
            continue
        }
        val previous = if (i > 0) text[i - 1] else null
        // A doubled run is bold (or a rule): passed over whole.
        if (text.getOrNull(i + 1) == c || previous == c) {
            var j = i
            while (j < text.length && text[j] == c) j++
            // A run at the very end may still grow, or open an action with the next piece.
            if (!complete && j == text.length) return out.toString()
            out.append(text, i, j)
            i = j
            continue
        }
        val next = text.getOrNull(i + 1)
        if (next == null) {
            // A lone marker at the end of a reply still being written may open an action.
            if (!complete) return out.toString()
            out.append(c)
            i++
            continue
        }
        // Followed by a space ("width * height"), or inside a word (snake_case, 2*3): not an opener.
        if (next.isWhitespace() || (previous != null && previous.isLetterOrDigit())) {
            out.append(c)
            i++
            continue
        }
        when (val close = closingMarker(text, c, i + 1, complete)) {
            is Close.At -> {
                val inner = text.substring(i + 1, close.index)
                if (isAction(inner, text, i)) {
                    out.append(' ')
                } else {
                    out.append(text, i, close.index + 1)
                }
                i = close.index + 1
            }
            Close.Pending -> {
                // Not closed yet, on a line still being written: held back, unless it's grown past any action.
                val held = text.length - i
                if (!complete && held <= MAX_HELD) return out.toString()
                out.append(c)
                i++
            }
            Close.Never -> {
                out.append(c)
                i++
            }
        }
    }
    return out.toString()
}

private sealed interface Close {
    class At(val index: Int) : Close
    /** No close on this line so far, and the line may still go on. */
    data object Pending : Close
    /** No close: a newline or the limit came first, or the reply is done. */
    data object Never : Close
}

/** Where [marker], opened just before [from], closes on its line. */
private fun closingMarker(text: String, marker: Char, from: Int, complete: Boolean): Close {
    var j = from
    val limit = minOf(text.length, from + MAX_HELD)
    while (j < limit) {
        val c = text[j]
        if (c == '\n') return Close.Never
        if (c == '`') {
            // Code inside a span keeps it open; past it the search goes on.
            val end = text.indexOf('`', j + 1)
            if (end < 0) return if (complete) Close.Never else Close.Pending
            j = end + 1
            continue
        }
        if (c != marker) {
            j++
            continue
        }
        val next = text.getOrNull(j + 1)
        // Doubled: bold inside, not a close.
        if (next == marker) {
            j += 2
            continue
        }
        // After a space it closes nothing ("a * b").
        if (text[j - 1].isWhitespace()) {
            j++
            continue
        }
        // Whether it closes (one inside a word, like 4*5, doesn't) is known once the next character comes.
        if (next == null && !complete) return Close.Pending
        if (next != null && next.isLetterOrDigit() && text[j - 1].isLetterOrDigit()) {
            j++
            continue
        }
        return Close.At(j)
    }
    return if (!complete && limit == text.length && text.length - from < MAX_HELD) Close.Pending else Close.Never
}

/**
 * Whether the span [inner], opened at [open] in [text], is a narrated action rather than emphasis: long enough, or
 * standing at the start of a line or a sentence.
 */
private fun isAction(inner: String, text: String, open: Int): Boolean {
    if (!inner.any { it.isLetter() }) return false
    // A label in italics (`*Note:*`) is read.
    if (inner.trimEnd().endsWith(':')) return false
    if (inner.trim().split(SPACES).size >= ACTION_MIN_WORDS) return true
    var k = open - 1
    while (k >= 0 && (text[k] == ' ' || text[k] == '\t')) k--
    // A quote or bracket before it still leaves it at a sentence's start.
    while (k >= 0 && text[k] in "\"'(“‘") k--
    return k < 0 || text[k] == '\n' || text[k] in ".!?…:;。！？"
}

/** `[[audio_as_voice]]` and the like: Hermes's directives on how a reply is delivered. */
private val DELIVERY_TAG = Regex("""\[\[\s*[A-Za-z][\w:.\- ]{0,60}\]\]""")

/** `[MOOD:happy]`, any mood, any case. */
private val MOOD_TAG_ANY = Regex("""\[\s*mood\s*:\s*[A-Za-z_-]{1,24}\s*]""", RegexOption.IGNORE_CASE)

/** The start of a directive: `[`, `[[`, `[[audio_as`, `[[audio_as_voice]` (one bracket closed of two). */
private val PARTIAL_DELIVERY = Regex("""\[(?:\[\s*(?:[A-Za-z][\w:.\- ]*]?)?)?""")
private val PARTIAL_MOOD = Regex("""\[\s*(?:m(?:o(?:o(?:d(?:\s*:\s*[A-Za-z_-]*)?)?)?)?)?""", RegexOption.IGNORE_CASE)
private val SPACES = Regex("""\s+""")

/** An action has at least this many words; fewer, in the middle of a sentence, is emphasis. */
private const val ACTION_MIN_WORDS = 3

/** The longest an action plausibly runs; an opener held longer than this without a close is text. */
private const val MAX_HELD = 400

/** The longest a directive or mood tag runs before it can't be one. */
private const val MAX_TAG = 64
