package dev.hermeskotlin.ui.chat

/**
 * Whether [bytes] are an SVG picture: an `<svg` element within the first few kilobytes, after any byte-order mark,
 * XML declaration, comments or doctype. Read before decoding, as no raster decoder takes SVG.
 */
internal fun isSvg(bytes: ByteArray): Boolean {
    if (bytes.size < 5) return false
    val head = bytes.copyOf(minOf(bytes.size, SVG_SNIFF_BYTES)).decodeToString().trimStart('\uFEFF').trimStart()
    if (!head.startsWith("<")) return false
    return SVG_ROOT.containsMatchIn(head)
}

/** How large an SVG is drawn: its own size, scaled so its longer edge is [maxEdge] (capped at [SVG_MAX_EDGE]). */
internal fun svgRasterSize(width: Float, height: Float, maxEdge: Int): Pair<Int, Int>? {
    if (width <= 0f || height <= 0f || !width.isFinite() || !height.isFinite()) return null
    val edge = minOf(maxEdge, SVG_MAX_EDGE).toFloat()
    val scale = edge / maxOf(width, height)
    return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
}

/** The size an SVG with no size or view box of its own is taken to have. */
internal const val SVG_FALLBACK_EDGE = 512f

/** A vector draws sharp at any size, so a small icon is drawn large; this keeps a big one's bitmap bounded. */
private const val SVG_MAX_EDGE = 1600

private const val SVG_SNIFF_BYTES = 4096

private val SVG_ROOT = Regex("<svg[\\s>/]", RegexOption.IGNORE_CASE)
