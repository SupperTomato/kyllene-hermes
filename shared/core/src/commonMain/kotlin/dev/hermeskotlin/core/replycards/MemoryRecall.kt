package dev.hermeskotlin.core.replycards

/**
 * What a turn's memory recall left behind, for showing only (nothing sent to or stored on the gateway changes):
 * the gateway's recall status line (`🧠 Provider — recalled 3 memories`, agent/memory_manager.py `describe_recall`),
 * and the `<memory-context>` block an external memory provider put into the user's prompt, which the gateway stores in
 * the user's row (agent/memory_context.py `build_memory_context_block`).
 */
object MemoryRecall {
    /** A recall: how many memories ([count] null when the provider said only "relevant memory"), and by whom. */
    data class Note(val count: Int?, val providers: List<String>)

    /** A user's prompt with its recalled memory lifted out: what they wrote, the memory lines, and attached pictures. */
    data class Lifted(val text: String, val memory: String?, val memoryItems: Int, val attachedImages: List<String>)

    private const val OPEN = "<memory-context>"
    private const val CLOSE = "</memory-context>"
    private const val NOTE_START = "[System note:"
    private const val IMAGE_MARK = "[Image attached:"

    /**
     * The recall a `status.update` [text] reports, or null for any other status. Several providers' segments are joined
     * by two spaces; each ends `recalled N memories`, `recalled 1 memory` or `recalled relevant memory`.
     */
    fun note(text: String?): Note? {
        val t = text?.trim() ?: return null
        if (t.length > 2000 || "recalled" !in t) return null
        var total = 0
        var counted = false
        var any = false
        val providers = ArrayList<String>()
        var from = 0
        while (true) {
            val at = t.indexOf("recalled ", from)
            if (at < 0) break
            any = true
            val rest = t.substring(at + 9)
            val number = rest.takeWhile { it.isDigit() }
            if (number.isNotEmpty() && (rest.startsWith("$number memories") || rest.startsWith("$number memory"))) {
                total += number.toIntOrNull() ?: 0
                counted = true
            } else if (!rest.startsWith("relevant memory")) return null
            // The provider is between the segment's glyph and its dash.
            val segmentStart = t.lastIndexOf("  ", at).let { if (it < 0) 0 else it + 2 }
            val label = t.substring(segmentStart, at).trim().trimEnd('—', '-', '–').trim()
                .dropWhile { !it.isLetterOrDigit() }.trim()
            if (label.isNotEmpty()) providers += label.take(40)
            from = at + 9
        }
        if (!any) return null
        return Note(if (counted) total else null, providers)
    }

    /** [text] (a user's row as stored) with its `<memory-context>` blocks and image markers lifted out; null when it has none. */
    fun lift(text: String): Lifted? {
        val hasMemory = text.contains(OPEN)
        val hasImage = text.contains(IMAGE_MARK)
        if (!hasMemory && !hasImage) return null
        val kept = StringBuilder(text.length)
        val memory = StringBuilder()
        var i = 0
        while (i < text.length) {
            val open = text.indexOf(OPEN, i)
            if (open < 0) { kept.append(text, i, text.length); break }
            kept.append(text, i, open)
            val close = text.indexOf(CLOSE, open + OPEN.length)
            val inner = if (close < 0) text.substring(open + OPEN.length) else text.substring(open + OPEN.length, close)
            if (memory.isNotEmpty()) memory.append('\n')
            memory.append(withoutSystemNote(inner).trim())
            i = if (close < 0) text.length else close + CLOSE.length
        }
        val images = ArrayList<String>()
        var rest = kept.toString()
        if (hasImage) {
            val out = StringBuilder(rest.length)
            var j = 0
            while (j < rest.length) {
                val at = rest.indexOf(IMAGE_MARK, j)
                if (at < 0) { out.append(rest, j, rest.length); break }
                val end = rest.indexOf(']', at)
                if (end < 0 || end - at > 1200) { out.append(rest, j, rest.length); break }
                out.append(rest, j, at)
                rest.substring(at + IMAGE_MARK.length, end).trim().takeIf { it.isNotEmpty() }?.let(images::add)
                j = end + 1
            }
            rest = out.toString()
        }
        val memoryText = memory.toString().trim().takeIf { it.isNotEmpty() }
        if (memoryText == null && images.isEmpty()) return null
        return Lifted(rest.trim(), memoryText, memoryText?.let(::countItems) ?: 0, images)
    }

    private fun withoutSystemNote(inner: String): String {
        val at = inner.indexOf(NOTE_START)
        if (at < 0) return inner
        val end = inner.indexOf(']', at)
        return if (end < 0) inner else inner.substring(0, at) + inner.substring(end + 1)
    }

    /** How many memories a block holds: its list items, else its non-blank paragraphs. */
    fun countItems(memory: String): Int {
        var items = 0
        var paragraphs = 0
        var inParagraph = false
        for (raw in memory.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) { inParagraph = false; continue }
            if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") || line.firstOrNull()?.isDigit() == true && (line.contains(". ") || line.contains(") "))) items++
            if (!inParagraph) { paragraphs++; inParagraph = true }
            // Headings (`## Facts`) aren't memories.
            if (line.startsWith("#")) paragraphs--
        }
        return if (items > 0) items else paragraphs.coerceAtLeast(0)
    }
}
