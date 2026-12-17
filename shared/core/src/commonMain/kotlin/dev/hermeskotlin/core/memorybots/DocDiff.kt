package dev.hermeskotlin.core.memorybots

/** One line of a document diff: kept, taken out, or put in. */
data class DocDiffLine(val kind: Kind, val text: String) {
    enum class Kind { Same, Removed, Added }
}

/** A whole-document diff: its lines and the counts a review shows ("+3 −1"). */
data class DocDiff(val lines: List<DocDiffLine>) {
    val added: Int get() = lines.count { it.kind == DocDiffLine.Kind.Added }
    val removed: Int get() = lines.count { it.kind == DocDiffLine.Kind.Removed }
    val unchanged: Boolean get() = added == 0 && removed == 0

    /**
     * As a unified diff of [path] with [context] lines around each change, which the app's GitHub-style diff view
     * draws with both sides' line numbers.
     */
    fun unified(path: String, context: Int = 3): String {
        if (unchanged) return ""
        val out = StringBuilder("--- a/$path\n+++ b/$path\n")
        // Positions on each side before every line, to number the hunks.
        val oldAt = IntArray(lines.size + 1)
        val newAt = IntArray(lines.size + 1)
        for (i in lines.indices) {
            oldAt[i + 1] = oldAt[i] + if (lines[i].kind != DocDiffLine.Kind.Added) 1 else 0
            newAt[i + 1] = newAt[i] + if (lines[i].kind != DocDiffLine.Kind.Removed) 1 else 0
        }
        val changed = lines.indices.filter { lines[it].kind != DocDiffLine.Kind.Same }
        var i = 0
        while (i < changed.size) {
            val start = (changed[i] - context).coerceAtLeast(0)
            var end = (changed[i] + context).coerceAtMost(lines.lastIndex)
            var j = i + 1
            while (j < changed.size && changed[j] - context <= end + 1) {
                end = (changed[j] + context).coerceAtMost(lines.lastIndex)
                j++
            }
            val hunk = lines.subList(start, end + 1)
            val oldCount = hunk.count { it.kind != DocDiffLine.Kind.Added }
            val newCount = hunk.count { it.kind != DocDiffLine.Kind.Removed }
            out.append("@@ -${if (oldCount == 0) oldAt[start] else oldAt[start] + 1},$oldCount +${if (newCount == 0) newAt[start] else newAt[start] + 1},$newCount @@\n")
            for (line in hunk) {
                out.append(
                    when (line.kind) {
                        DocDiffLine.Kind.Same -> ' '
                        DocDiffLine.Kind.Removed -> '-'
                        DocDiffLine.Kind.Added -> '+'
                    },
                ).append(line.text).append('\n')
            }
            i = j
        }
        return out.toString()
    }

    companion object {
        /** Above this many line pairs the middle is shown as taken out and put in whole, to keep it quick. */
        private const val MAX_CELLS = 1_000_000L

        /** The line diff from [old] to [new]: the longest run of kept lines, the rest taken out or put in. */
        fun of(old: String, new: String): DocDiff {
            val a = old.replace("\r\n", "\n").split('\n')
            val b = new.replace("\r\n", "\n").split('\n')
            var head = 0
            while (head < a.size && head < b.size && a[head] == b[head]) head++
            var tail = 0
            while (tail < a.size - head && tail < b.size - head && a[a.size - 1 - tail] == b[b.size - 1 - tail]) tail++
            val midA = a.subList(head, a.size - tail)
            val midB = b.subList(head, b.size - tail)
            val out = ArrayList<DocDiffLine>(a.size + b.size)
            a.subList(0, head).forEach { out += DocDiffLine(DocDiffLine.Kind.Same, it) }
            if (midA.size.toLong() * midB.size > MAX_CELLS) {
                midA.forEach { out += DocDiffLine(DocDiffLine.Kind.Removed, it) }
                midB.forEach { out += DocDiffLine(DocDiffLine.Kind.Added, it) }
            } else {
                out += lcs(midA, midB)
            }
            a.subList(a.size - tail, a.size).forEach { out += DocDiffLine(DocDiffLine.Kind.Same, it) }
            return DocDiff(out)
        }

        private fun lcs(a: List<String>, b: List<String>): List<DocDiffLine> {
            val n = a.size
            val m = b.size
            // Lengths of the longest common run from (i, j) onwards.
            val table = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
                table[i][j] = if (a[i] == b[j]) table[i + 1][j + 1] + 1 else maxOf(table[i + 1][j], table[i][j + 1])
            }
            val out = ArrayList<DocDiffLine>(n + m)
            var i = 0
            var j = 0
            while (i < n && j < m) {
                when {
                    a[i] == b[j] -> { out += DocDiffLine(DocDiffLine.Kind.Same, a[i]); i++; j++ }
                    table[i + 1][j] >= table[i][j + 1] -> { out += DocDiffLine(DocDiffLine.Kind.Removed, a[i]); i++ }
                    else -> { out += DocDiffLine(DocDiffLine.Kind.Added, b[j]); j++ }
                }
            }
            while (i < n) out += DocDiffLine(DocDiffLine.Kind.Removed, a[i++])
            while (j < m) out += DocDiffLine(DocDiffLine.Kind.Added, b[j++])
            return out
        }
    }
}
