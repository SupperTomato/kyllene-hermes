package dev.hermeskotlin.ui.files

/** One edit of the composer seen as a span: [text] went in at [start], where [replaced] characters were. */
data class FilesPastedSpan(val start: Int, val text: String, val replaced: Int)

/**
 * What one change of the composer from [before] to [after] put in, when it was one stretch of text (a paste, a
 * shared link, a keyboard suggestion): the longest common start and end are cut off and what's left in [after] is the
 * insert. Null when nothing went in.
 */
fun filesPastedSpan(before: String, after: String): FilesPastedSpan? {
    if (after == before) return null
    var prefix = 0
    val max = minOf(before.length, after.length)
    while (prefix < max && before[prefix] == after[prefix]) prefix++
    var suffix = 0
    while (suffix < max - prefix && before[before.length - 1 - suffix] == after[after.length - 1 - suffix]) suffix++
    val inserted = after.substring(prefix, after.length - suffix)
    if (inserted.isEmpty()) return null
    return FilesPastedSpan(prefix, inserted, before.length - suffix - prefix)
}

/** [text] as one bare web link (`https://…` with nothing around it but spaces), or null. */
fun filesBareUrl(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.length < 10 || trimmed.any { it.isWhitespace() }) return null
    val lower = trimmed.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
    val host = trimmed.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    if (host.isEmpty() || host.startsWith(".")) return null
    return trimmed
}

/** `@url:<link>`, the context reference Hermes fetches and reads when the prompt is sent (agent/context_references.py). */
fun filesUrlReference(url: String): String = "@url:$url"

/** The name a long paste goes as: `paste.txt`, then `paste-2.txt` and on, past those already in [taken]. */
fun filesPasteName(taken: Collection<String>): String {
    if ("paste.txt" !in taken) return "paste.txt"
    var n = 2
    while ("paste-$n.txt" in taken) n++
    return "paste-$n.txt"
}
