package dev.hermeskotlin.core.desktop4

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * One Markdown note of the vault: its [path] on the gateway, its path [relative] to the vault's folder, and its
 * [text] as read ([truncated] when the gateway cut it short: such a note is read-only here).
 */
data class Vault4Note(
    val path: String,
    val relative: String,
    val text: String,
    val truncated: Boolean = false,
) {
    /** The name a `[[link]]` uses: the file's name without `.md`. */
    val name: String get() = relative.substringAfterLast('/').removeSuffix(".md").removeSuffix(".markdown")

    /** The folder inside the vault ("" at its top). */
    val folder: String get() = relative.substringBeforeLast('/', "")

    /** The vault's top folder it lives in, which gives it its colour in the graph ("" at the top). */
    val region: String get() = relative.substringBefore('/', "").takeIf { '/' in relative }.orEmpty()
}

/** A `[[target#heading|alias]]` in a note. [embed] for `![[…]]`. */
data class Vault4Link(val target: String, val heading: String? = null, val alias: String? = null, val embed: Boolean = false)

/**
 * The `[[wikilinks]]` of [text], in order, outside fenced code blocks and inline code. Scanned by hand (no regex over
 * the whole note). Adapted from mr-september/hermes-plexus (MIT) src/edges.ts.
 */
fun vault4Links(text: String): List<Vault4Link> {
    val links = mutableListOf<Vault4Link>()
    var fence: String? = null
    for (raw in text.split('\n')) {
        val line = raw.trimEnd('\r')
        val trimmed = line.trimStart()
        val opener = trimmed.takeWhile { it == '`' || it == '~' }
        if (opener.length >= 3 && opener.all { it == opener[0] }) {
            if (fence == null) {
                fence = opener
                continue
            } else if (opener[0] == fence[0] && opener.length >= fence.length && trimmed.length == opener.length) {
                fence = null
                continue
            }
        }
        if (fence != null) continue
        var i = 0
        var inCode = false
        while (i < line.length) {
            val c = line[i]
            if (c == '`') {
                inCode = !inCode
                i++
                continue
            }
            if (!inCode && c == '[' && i + 1 < line.length && line[i + 1] == '[') {
                val close = line.indexOf("]]", i + 2)
                if (close < 0) break
                val inner = line.substring(i + 2, close)
                if (inner.isNotBlank() && '[' !in inner) {
                    val embed = i > 0 && line[i - 1] == '!'
                    val alias = inner.substringAfter('|', "").takeIf { '|' in inner }?.trim()
                    val beforeAlias = inner.substringBefore('|')
                    val heading = beforeAlias.substringAfter('#', "").takeIf { '#' in beforeAlias }?.trim()
                    val target = beforeAlias.substringBefore('#').trim()
                    if (target.isNotEmpty()) links += Vault4Link(target, heading, alias, embed)
                }
                i = close + 2
                continue
            }
            i++
        }
    }
    return links
}

/** The vault as a graph: notes are nodes, resolved links are edges (one per pair and direction). */
class Vault4Index(val notes: List<Vault4Note>) {
    private val byName: Map<String, List<Int>> = notes.indices.groupBy { notes[it].name.lowercase() }
    private val byRelative: Map<String, Int> = notes.indices.associateBy { notes[it].relative.lowercase().removeSuffix(".md") }

    /** Each note's links, as written. */
    val links: List<List<Vault4Link>> = notes.map { runCatching { vault4Links(it.text) }.getOrDefault(emptyList()) }

    /** Resolved edges, from → to (indices into [notes]), no self-links, no duplicates. */
    val edges: List<Pair<Int, Int>>

    /** Link targets that name no note in the vault, by the note they're in. */
    val unresolved: Map<Int, List<String>>

    init {
        val found = LinkedHashSet<Pair<Int, Int>>()
        val missing = mutableMapOf<Int, MutableList<String>>()
        links.forEachIndexed { from, list ->
            for (link in list) {
                val to = resolve(link.target, from)
                if (to == null) missing.getOrPut(from) { mutableListOf() }.let { if (link.target !in it) it += link.target }
                else if (to != from) found += from to to
            }
        }
        edges = found.toList()
        unresolved = missing
    }

    /**
     * The note [target] names: a path inside the vault (`folder/Note`), else a name, the one nearest [from]'s folder
     * when several share it (Obsidian's shortest-path rule, roughly). Null when none.
     */
    fun resolve(target: String, from: Int? = null): Int? {
        val clean = target.trim().removeSuffix(".md").trimStart('/').lowercase()
        if (clean.isEmpty()) return null
        if ('/' in clean) {
            byRelative[clean]?.let { return it }
            return byRelative.entries.firstOrNull { it.key.endsWith("/$clean") }?.value
        }
        val candidates = byName[clean] ?: return null
        if (candidates.size == 1 || from == null) return candidates.first()
        val folder = notes[from].folder
        return candidates.firstOrNull { notes[it].folder == folder } ?: candidates.minByOrNull { notes[it].relative.count { c -> c == '/' } }
    }

    /** The notes that link to note [i], by name. */
    fun backlinks(i: Int): List<Int> = edges.filter { it.second == i }.map { it.first }.distinct().sortedBy { notes[it].name.lowercase() }

    /** The notes note [i] links to. */
    fun outgoing(i: Int): List<Int> = edges.filter { it.first == i }.map { it.second }.distinct()

    /** How many pairs of notes are linked (one either way, or both, count once): the lines the graph draws. */
    val linkedPairs: Int by lazy { edges.map { (a, b) -> minOf(a, b) to maxOf(a, b) }.distinct().size }

    /** How many links each note has, in and out. */
    val degree: IntArray by lazy { IntArray(notes.size).also { d -> edges.forEach { (a, b) -> d[a]++; d[b]++ } } }

    /** The notes whose name holds [partial], those starting with it first: the `[[` completion. */
    fun complete(partial: String, limit: Int = 8): List<Vault4Note> {
        val q = partial.trim().lowercase()
        val names = notes.distinctBy { it.name.lowercase() }
        if (q.isEmpty()) return names.sortedByDescending { degree[notes.indexOf(it)] }.take(limit)
        return names.filter { q in it.name.lowercase() }
            .sortedWith(compareBy<Vault4Note> { !it.name.lowercase().startsWith(q) }.thenBy { it.name.length }.thenBy { it.name.lowercase() })
            .take(limit)
    }

    /** The note at [path], or null. */
    fun indexOf(path: String): Int? = notes.indexOfFirst { it.path == path }.takeIf { it >= 0 }

    /** The vault's top folders, in a fixed order, which give the graph's regions their colours. */
    val regions: List<String> by lazy { notes.map { it.region }.distinct().sorted() }
}

/** The text before the cursor ends with an open `[[` and what's typed after it (no `]]`, no new line): that text. */
fun vault4OpenLink(before: String): String? {
    val open = before.lastIndexOf("[[")
    if (open < 0) return null
    val typed = before.substring(open + 2)
    if ("]]" in typed || '\n' in typed || typed.length > 120) return null
    return typed
}

/**
 * [text] with its links to the note called [oldName] pointing to [newName] instead, keeping each link's heading,
 * alias and any folder written before the name. Links inside code are left alone. Adapted from mr-september/
 * hermes-plexus (MIT) src/files.ts (rename with link updates).
 */
fun vault4RenameLinks(text: String, oldName: String, newName: String): String {
    if (oldName.equals(newName, ignoreCase = false) || oldName.isBlank()) return text
    val out = StringBuilder()
    var fence: String? = null
    val lines = text.split('\n')
    lines.forEachIndexed { n, raw ->
        val trimmed = raw.trimStart()
        val opener = trimmed.takeWhile { it == '`' || it == '~' }
        if (opener.length >= 3 && opener.all { it == opener[0] }) {
            fence = if (fence == null) opener else if (opener[0] == fence!![0] && trimmed.length == opener.length) null else fence
            out.append(raw)
        } else if (fence != null) {
            out.append(raw)
        } else {
            out.append(renameInLine(raw, oldName, newName))
        }
        if (n < lines.lastIndex) out.append('\n')
    }
    return out.toString()
}

private fun renameInLine(line: String, oldName: String, newName: String): String {
    val sb = StringBuilder()
    var i = 0
    var inCode = false
    while (i < line.length) {
        val c = line[i]
        if (c == '`') {
            inCode = !inCode
            sb.append(c)
            i++
            continue
        }
        if (!inCode && c == '[' && i + 1 < line.length && line[i + 1] == '[') {
            val close = line.indexOf("]]", i + 2)
            if (close < 0) {
                sb.append(line, i, line.length)
                break
            }
            val inner = line.substring(i + 2, close)
            val cut = inner.indexOfFirst { it == '#' || it == '|' }.let { if (it < 0) inner.length else it }
            val target = inner.substring(0, cut)
            val folder = target.substringBeforeLast('/', "")
            val name = target.substringAfterLast('/')
            val renamed = if (name.trim().removeSuffix(".md").equals(oldName, ignoreCase = true)) {
                (if (folder.isEmpty()) "" else "$folder/") + newName + inner.substring(cut)
            } else {
                inner
            }
            sb.append("[[").append(renamed).append("]]")
            i = close + 2
            continue
        }
        sb.append(c)
        i++
    }
    return sb.toString()
}

/**
 * Where each note sits in the graph, in a unit square: a force layout (links pull, every pair pushes), started with
 * each top folder in its own wedge, so folders gather as regions. Deterministic for the same vault.
 * Adapted from mr-september/hermes-plexus (MIT) src/layout.ts and src/regions.ts (Fruchterman-Reingold).
 */
fun vault4Layout(index: Vault4Index, iterations: Int = 120): List<Pair<Float, Float>> {
    val n = index.notes.size
    if (n == 0) return emptyList()
    if (n == 1) return listOf(0.5f to 0.5f)
    val random = Random(n * 31 + index.edges.size)
    val regions = index.regions
    val x = DoubleArray(n)
    val y = DoubleArray(n)
    for (i in 0 until n) {
        val region = regions.indexOf(index.notes[i].region).coerceAtLeast(0)
        val angle = 2 * PI * (region + 0.15 + random.nextDouble() * 0.7) / max(1, regions.size)
        val radius = if (regions.size <= 1) random.nextDouble() * 0.4 else 0.15 + random.nextDouble() * 0.3
        x[i] = 0.5 + radius * cos(angle)
        y[i] = 0.5 + radius * sin(angle)
    }
    // Big vaults: a sample of pairs pushes, so it stays quick.
    val k = sqrt(1.0 / n) * 0.9
    val dx = DoubleArray(n)
    val dy = DoubleArray(n)
    var temperature = 0.1
    val sample = n > 400
    for (step in 0 until iterations) {
        dx.fill(0.0)
        dy.fill(0.0)
        for (i in 0 until n) {
            val others = if (sample) (0 until 200).map { random.nextInt(n) } else (0 until n).toList()
            for (j in others) {
                if (j == i) continue
                var ddx = x[i] - x[j]
                var ddy = y[i] - y[j]
                var d = sqrt(ddx * ddx + ddy * ddy)
                if (d < 1e-6) {
                    ddx = random.nextDouble() * 1e-3
                    ddy = random.nextDouble() * 1e-3
                    d = 1e-3
                }
                // Notes of other folders push a little harder, keeping regions apart.
                val push = k * k / d * (if (index.notes[i].region != index.notes[j].region) 1.3 else 1.0) * (if (sample) n / 200.0 else 1.0)
                dx[i] += ddx / d * push
                dy[i] += ddy / d * push
            }
        }
        for ((a, b) in index.edges) {
            val ddx = x[a] - x[b]
            val ddy = y[a] - y[b]
            val d = max(sqrt(ddx * ddx + ddy * ddy), 1e-6)
            val pull = d * d / k
            dx[a] -= ddx / d * pull
            dy[a] -= ddy / d * pull
            dx[b] += ddx / d * pull
            dy[b] += ddy / d * pull
        }
        for (i in 0 until n) {
            // A gentle pull to the middle keeps unlinked notes from drifting off.
            dx[i] += (0.5 - x[i]) * k * 0.5
            dy[i] += (0.5 - y[i]) * k * 0.5
            val d = max(sqrt(dx[i] * dx[i] + dy[i] * dy[i]), 1e-9)
            val moved = min(d, temperature)
            x[i] += dx[i] / d * moved
            y[i] += dy[i] / d * moved
        }
        temperature = max(0.002, temperature * 0.96)
    }
    // Each axis fitted to the canvas with a margin, so a wide pane is used across its width.
    val minX = x.min()
    val maxX = x.max()
    val minY = y.min()
    val maxY = y.max()
    // A wider margin than the dots need: their names are drawn under them, centred.
    fun fit(v: Double, lo: Double, hi: Double): Float = if (hi - lo < 1e-6) 0.5f else (0.12 + 0.76 * (v - lo) / (hi - lo)).toFloat()
    return (0 until n).map { i -> fit(x[i], minX, maxX) to fit(y[i], minY, maxY) }
}

/**
 * [text] for the note's preview: each `[[target#heading|alias]]` outside code becomes a Markdown link to [href] of its
 * target, shown as its alias (or its target), so a tap follows it inside the vault.
 */
fun vault4PreviewMarkdown(text: String, href: (String) -> String): String {
    val out = StringBuilder()
    var fence: String? = null
    val lines = text.split('\n')
    lines.forEachIndexed { n, raw ->
        val trimmed = raw.trimStart()
        val opener = trimmed.takeWhile { it == '`' || it == '~' }
        if (opener.length >= 3 && opener.all { it == opener[0] }) {
            fence = if (fence == null) opener else if (opener[0] == fence!![0] && trimmed.length == opener.length) null else fence
            out.append(raw)
        } else if (fence != null) {
            out.append(raw)
        } else {
            out.append(previewLine(raw, href))
        }
        if (n < lines.lastIndex) out.append('\n')
    }
    return out.toString()
}

private fun previewLine(line: String, href: (String) -> String): String {
    val sb = StringBuilder()
    var i = 0
    var inCode = false
    while (i < line.length) {
        val c = line[i]
        if (c == '`') {
            inCode = !inCode
            sb.append(c)
            i++
            continue
        }
        if (!inCode && c == '[' && i + 1 < line.length && line[i + 1] == '[') {
            val close = line.indexOf("]]", i + 2)
            if (close < 0) {
                sb.append(line, i, line.length)
                break
            }
            val inner = line.substring(i + 2, close)
            val target = inner.substringBefore('|').substringBefore('#').trim()
            val shown = (inner.substringAfter('|', "").takeIf { '|' in inner } ?: inner.substringBefore('|')).trim()
            // An embed (`![[…]]`) shows as its name: the picture itself isn't read.
            if (sb.endsWith("!")) sb.setLength(sb.length - 1)
            if (target.isEmpty()) sb.append("[[").append(inner).append("]]")
            else sb.append('[').append(shown.replace("[", "").replace("]", "")).append("](").append(href(target)).append(')')
            i = close + 2
            continue
        }
        sb.append(c)
        i++
    }
    return sb.toString()
}

/** The preview's links to notes: `luna-vault:` and the target, percent-encoded. */
const val VAULT4_LINK_SCHEME = "luna-vault:"

fun vault4LinkHref(target: String): String = VAULT4_LINK_SCHEME + buildString {
    for (b in target.encodeToByteArray()) {
        val c = (b.toInt() and 0xff).toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~/") append(c)
        else append('%').append(((b.toInt() and 0xff) + 0x100).toString(16).substring(1).uppercase())
    }
}

/** The note name a preview link points at; null for any other link. */
fun vault4LinkTarget(href: String): String? {
    if (!href.startsWith(VAULT4_LINK_SCHEME)) return null
    val raw = href.removePrefix(VAULT4_LINK_SCHEME)
    val bytes = ArrayList<Byte>()
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        val hex = if (c == '%' && i + 2 < raw.length + 1 && i + 3 <= raw.length) raw.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (hex != null) {
            bytes += hex.toByte()
            i += 3
        } else {
            bytes += c.toString().encodeToByteArray().toList()
            i++
        }
    }
    return bytes.toByteArray().decodeToString()
}
