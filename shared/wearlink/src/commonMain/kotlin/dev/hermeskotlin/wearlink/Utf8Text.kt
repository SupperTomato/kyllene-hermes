package dev.hermeskotlin.wearlink

/*
 * Text measured and cut in UTF-8 bytes, for a device that counts it that way (the voice pendant's screen). Cuts fall
 * between characters, never inside one, so every piece is text of its own.
 */

/** [text]'s length in UTF-8 bytes. */
fun utf8Size(text: String): Int {
    var bytes = 0
    var i = 0
    while (i < text.length) {
        val c = text[i]
        bytes += when {
            c.code < 0x80 -> 1
            c.code < 0x800 -> 2
            c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate() -> {
                i++
                4
            }
            else -> 3
        }
        i++
    }
    return bytes
}

/** The most of [text], from char [from], that fits in [maxBytes] UTF-8 bytes, ending between two characters. */
fun takeUtf8(text: String, maxBytes: Int, from: Int = 0): String {
    var bytes = 0
    var i = from
    while (i < text.length) {
        val c = text[i]
        val pair = c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()
        val size = when {
            c.code < 0x80 -> 1
            c.code < 0x800 -> 2
            pair -> 4
            else -> 3
        }
        if (bytes + size > maxBytes) break
        bytes += size
        i += if (pair) 2 else 1
    }
    return text.substring(from, i)
}

/** [text] cut to [maxBytes] UTF-8 bytes, at a word where it can be, with "..." where it was cut. */
fun clipUtf8(text: String, maxBytes: Int): String {
    if (utf8Size(text) <= maxBytes) return text
    val kept = takeUtf8(text, maxBytes - ELLIPSIS.length)
    val cut = kept.lastIndexOf(' ').takeIf { it > kept.length * 3 / 4 } ?: kept.length
    return kept.substring(0, cut).trimEnd() + ELLIPSIS
}

/** Not every small screen's font has "…"; three dots read the same. */
private const val ELLIPSIS = "..."
