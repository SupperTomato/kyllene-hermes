package dev.hermeskotlin.core.voice

/**
 * One word of a dictation as it was written: what comes before it ("(", a quote), the word, and what comes after it
 * (a comma, a full stop). [key] is how words are compared: lower case, letters and digits only.
 */
internal data class DictationWord(val leading: String, val core: String, val trailing: String) {
    val key: String get() = core.lowercase().filter { it.isLetterOrDigit() }

    /** A full stop, `!` or `?` closes it. */
    val endsSentence: Boolean get() = trailing.any { it in ".!?。！？" }

    override fun toString() = leading + core + trailing
}

private val SPACES = Regex("""\s+""")

/** [text] cut into words at its spaces, each with its punctuation held apart. */
internal fun dictationWords(text: String): List<DictationWord> = text.trim().split(SPACES).filter { it.isNotEmpty() }.map { token ->
    var start = 0
    var end = token.length
    while (start < end && !token[start].isLetterOrDigit()) start++
    while (end > start && !token[end - 1].isLetterOrDigit()) end--
    // A token of punctuation alone ("—", "...") keeps it as its word.
    if (start == end) DictationWord("", token, "") else DictationWord(token.substring(0, start), token.substring(start, end), token.substring(end))
}

/** [words] written back, one space apart. */
internal fun joinDictationWords(words: List<DictationWord>): String = words.joinToString(" ")

/** One stretch of a word diff: [old] and [new] index ranges, equal or changed. */
internal data class WordHunk(val old: IntRange, val new: IntRange, val equal: Boolean)

/**
 * The word diff of [old] against [new] (their keys), longest common subsequence first, as runs of equal and changed
 * words. Long texts (past [MAX_DIFF_WORDS]) come back as one change: nothing can be learned from a rewrite that size.
 */
internal fun wordDiff(old: List<String>, new: List<String>): List<WordHunk> {
    if (old.size > MAX_DIFF_WORDS || new.size > MAX_DIFF_WORDS) return listOf(WordHunk(old.indices, new.indices, false))
    val lcs = Array(old.size + 1) { IntArray(new.size + 1) }
    for (i in old.indices.reversed()) for (j in new.indices.reversed()) {
        lcs[i][j] = if (old[i] == new[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
    }
    val hunks = mutableListOf<WordHunk>()
    var i = 0
    var j = 0
    var changeFrom: Pair<Int, Int>? = null
    var equalFrom: Pair<Int, Int>? = null
    fun closeChange() {
        changeFrom?.let { (oi, nj) -> hunks += WordHunk(oi until i, nj until j, false) }
        changeFrom = null
    }
    fun closeEqual() {
        equalFrom?.let { (oi, nj) -> hunks += WordHunk(oi until i, nj until j, true) }
        equalFrom = null
    }
    while (i < old.size || j < new.size) {
        if (i < old.size && j < new.size && old[i] == new[j]) {
            closeChange()
            if (equalFrom == null) equalFrom = i to j
            i++
            j++
        } else {
            closeEqual()
            if (changeFrom == null) changeFrom = i to j
            if (j < new.size && (i == old.size || lcs[i][j + 1] >= lcs[i + 1][j])) j++ else i++
        }
    }
    closeChange()
    closeEqual()
    return hunks
}

/** How alike [a] and [b] are, 0 to 1: one less the share of the longer one an edit distance changes. */
internal fun wordSimilarity(a: String, b: String): Double {
    if (a.isEmpty() && b.isEmpty()) return 1.0
    var previous = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val current = IntArray(b.length + 1)
        current[0] = i
        for (j in 1..b.length) {
            current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        }
        previous = current
    }
    return 1.0 - previous[b.length].toDouble() / maxOf(a.length, b.length)
}

private const val MAX_DIFF_WORDS = 400
