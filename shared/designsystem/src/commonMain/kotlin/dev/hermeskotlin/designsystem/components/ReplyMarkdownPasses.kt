package dev.hermeskotlin.designsystem.components

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What the reply passes take from the app's settings. The defaults are the plain fixes, on: footnote chips and
 * `[[wikilinks]]`, no vault named, no rules of the user's own.
 */
@Immutable
data class ReplyMarkdownOptions(
    val footnoteChips: Boolean = true,
    val obsidianLinks: Boolean = true,
    /** The vault `[[Note]]` opens in; blank leaves it to Obsidian (its current vault). */
    val obsidianVault: String = "",
    val autoLinkRules: List<ReplyAutoLinkRule> = emptyList(),
    /** The chat's slash commands (lower-case, no slash) a reply links when it names one (ReplyCommandLinks.kt). */
    val commandNames: Set<String> = emptySet(),
    val openUiDirectives: Boolean = false,
)

/** One of the user's auto-link rules: matches of [pattern] link to [url], `$0`/`$1`… filled in. Only `https://` targets. */
@Immutable
data class ReplyAutoLinkRule(val pattern: String, val url: String)

/** The options every [MarkdownText] below uses; the app provides them from its settings. */
val LocalReplyMarkdownOptions = staticCompositionLocalOf { ReplyMarkdownOptions() }

/**
 * The repairs and rewrites a reply's Markdown goes through before it is drawn. They change only what's shown: the text
 * copied, read aloud, exported or sent back is the reply as written. Each pass leaves code alone (fences and code
 * spans) and the links already there, and costs nothing for a reply without what it looks for.
 */
object ReplyMarkdown {
    /** Link schemes the passes write for chips that open in the app rather than in a browser. */
    const val CITE = "luna-cite:"
    const val PILL = "luna-pill:"
    const val SESSION = "luna-session:"
    const val CONFIRM = "luna-confirm:"
    const val OBSIDIAN = "obsidian:"

    /** Fence languages the passes write for blocks drawn as something other than code (see [ReplyFenceRenderer]). */
    const val DETAILS_LANGUAGE = "luna-details"

    fun prepare(markdown: String, options: ReplyMarkdownOptions = ReplyMarkdownOptions()): String {
        var text = stripCitations(markdown)
        text = repairNestedFences(text)
        text = foldDetails(text)
        if (options.openUiDirectives) text = openUiDirectiveFences(text)
        if (options.footnoteChips) text = footnoteChips(text)
        text = linkCodeUrls(text)
        text = linkSessionRefs(text)
        if (options.obsidianLinks) text = linkObsidian(text, options.obsidianVault)
        if (options.autoLinkRules.isNotEmpty()) text = applyLinkRules(text, options.autoLinkRules)
        if (options.commandNames.isNotEmpty()) text = ReplyCommandLinks.link(text, options.commandNames)
        // Bold and italics next to Chinese punctuation (ReplyCjkEmphasis.kt), last so the links made above are kept.
        text = ReplyCjkEmphasis.fix(text)
        return text
    }

    /**
     * [prepare] for drawing: a pass that fails on something no test foresaw leaves the reply as written (no chips,
     * no repairs) instead of crashing the screen that draws it. Every reply goes through here, so this stays cheap.
     */
    fun prepareOrKeep(markdown: String, options: ReplyMarkdownOptions = ReplyMarkdownOptions()): String =
        runCatching { prepare(markdown, options) }.getOrDefault(markdown)

    // ── OpenAI citation markers ────────────────────────────────────────────────────────────────────────────────────

    private val CITATION = Regex("""[ \t]?\uE200[A-Za-z_]*(?:\uE202[^\uE200\uE201\uE202\n]*)*\uE201""")

    /** A marker cut short where a stream (or a block) ends, still waiting for its close. */
    private val PARTIAL_CITATION = Regex("""[ \t]?\uE200[A-Za-z_]*(?:\uE202[^\uE200\uE201\uE202\s]*)*$""")

    /**
     * The private-use citation markers OpenAI and Codex models write after a web search (`\uE200cite\uE202turn0search3
     * \uE201`), gone from the prose: the gateway sends them without their sources, so they draw as boxes. One written in
     * code is an example and stays. Between two words one space is left; at an emphasis edge, before punctuation or at
     * a line's end, none, so `**bold**` stays bold.
     */
    fun stripCitations(markdown: String): String {
        if (markdown.none { it in '\uE200'..'\uE202' }) return markdown
        return mapProse(markdown, protectUrls = false, protectLinks = false) { prose ->
            val stripped = CITATION.replace(prose) { match ->
                val before = prose.getOrNull(match.range.first - 1)
                val after = prose.getOrNull(match.range.last + 1)
                when {
                    before == null || after == null || before.isWhitespace() || after.isWhitespace() -> ""
                    before in EMPHASIS || after in EMPHASIS -> ""
                    after in ".,;:!?)]}\"'…" -> ""
                    match.value.first().isWhitespace() -> " "
                    else -> ""
                }
            }
            PARTIAL_CITATION.replace(stripped, "").filterNot { it in '\uE200'..'\uE202' }
        }
    }

    private const val EMPHASIS = "*_~"

    // ── Nested fences ──────────────────────────────────────────────────────────────────────────────────────────────

    private val MARKDOWN_LANGUAGES = setOf("md", "markdown", "mdown", "mkd", "gfm")

    /**
     * A ```` ```markdown ```` block that holds its own ```` ``` ```` fences (a README written inline) would end at the
     * first inner close, spilling the rest of the reply out of the block. The outer fence is made one longer than the
     * longest inner one, so the block holds. Inner fences that open with a language and close bare pair up; the first
     * bare fence with none open is the block's own close. A block still streaming is repaired at its opening.
     */
    fun repairNestedFences(markdown: String): String {
        if ("```" !in markdown && "~~~" !in markdown) return markdown
        val lines = markdown.split('\n').toMutableList()
        var changed = false
        var i = 0
        while (i < lines.size) {
            val open = Fence.open(lines[i])
            if (open == null) {
                i++
                continue
            }
            val language = open.info.substringBefore(' ').lowercase()
            if (language !in MARKDOWN_LANGUAGES) {
                i = (open.closeAfter(lines, i) ?: lines.size) + 1
                continue
            }
            var depth = 0
            var longestInner = 0
            var close = -1
            for (j in i + 1 until lines.size) {
                val fence = Fence.any(lines[j]) ?: continue
                if (fence.marker != open.marker) continue
                when {
                    fence.info.isNotEmpty() -> {
                        depth++
                        longestInner = maxOf(longestInner, fence.length)
                    }
                    depth > 0 -> {
                        depth--
                        longestInner = maxOf(longestInner, fence.length)
                    }
                    fence.length >= open.length -> {
                        close = j
                        break
                    }
                }
            }
            if (longestInner >= open.length) {
                val length = longestInner + 1
                lines[i] = open.indent + open.marker.toString().repeat(length) + open.rest
                if (close >= 0) {
                    val closing = Fence.any(lines[close])!!
                    lines[close] = closing.indent + open.marker.toString().repeat(length)
                }
                changed = true
            }
            i = if (close >= 0) close + 1 else lines.size
        }
        return if (changed) lines.joinToString("\n") else markdown
    }

    // ── <details> ──────────────────────────────────────────────────────────────────────────────────────────────────

    private val DETAILS_OPEN = Regex("""^\s{0,3}<details(\s[^>]*)?>(.*)$""", RegexOption.IGNORE_CASE)
    private val DETAILS_CLOSE = Regex("""</details\s*>""", RegexOption.IGNORE_CASE)
    private val DETAILS_ANY_OPEN = Regex("""<details(\s[^>]*)?>""", RegexOption.IGNORE_CASE)
    private val SUMMARY = Regex("""^\s*<summary(\s[^>]*)?>(.*?)</summary\s*>(.*)$""", RegexOption.IGNORE_CASE)

    /**
     * An HTML `<details><summary>…</summary>…</details>` block, which the Markdown renderer would show as raw tags,
     * becomes a fenced block of [DETAILS_LANGUAGE] that draws as a folded section (see [DetailsFenceRenderer]): its
     * summary in the fence's info, `:open` when it starts open, its content inside, Markdown still. Nested ones fold
     * when their section draws. One still streaming runs to the end.
     */
    fun foldDetails(markdown: String): String {
        if (!markdown.contains("<details", ignoreCase = true)) return markdown
        val lines = markdown.split('\n')
        val out = ArrayList<String>(lines.size)
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val fence = Fence.open(line)
            if (fence != null) {
                val end = fence.closeAfter(lines, i) ?: (lines.size - 1)
                for (k in i..end) out += lines[k]
                i = end + 1
                continue
            }
            val open = DETAILS_OPEN.find(line)
            if (open == null) {
                out += line
                i++
                continue
            }
            val startsOpen = open.groupValues[1].contains("open", ignoreCase = true)
            // The summary may share the opening line or come on the next non-blank one.
            var rest = open.groupValues[2]
            var next = i + 1
            if (rest.isBlank()) {
                while (next < lines.size && lines[next].isBlank()) next++
                if (next < lines.size && SUMMARY.containsMatchIn(lines[next])) {
                    rest = lines[next]
                    next++
                } else {
                    rest = ""
                }
            }
            var summary = ""
            SUMMARY.find(rest)?.let { m ->
                summary = m.groupValues[2].trim()
                rest = m.groupValues[3]
            }
            // The body runs to the matching close, counting nested ones, outside code.
            val body = ArrayList<String>()
            var depth = 1
            var after: String? = null
            var pending: String? = rest.takeIf { it.isNotBlank() }
            var k = next
            var innerFence: Fence? = null
            while (depth > 0) {
                val current = pending ?: if (k < lines.size) lines[k++] else break
                pending = null
                val inside = innerFence
                if (inside != null) {
                    body += current
                    if (inside.closes(current)) innerFence = null
                    continue
                }
                val opened = Fence.open(current)
                if (opened != null) {
                    innerFence = opened
                    body += current
                    continue
                }
                depth += DETAILS_ANY_OPEN.findAll(current).count()
                val close = DETAILS_CLOSE.findAll(current).toList()
                var cut: Int? = null
                for (c in close) {
                    depth--
                    if (depth == 0) {
                        cut = c.range.first
                        after = current.substring(c.range.last + 1)
                        break
                    }
                }
                if (cut != null) {
                    current.substring(0, cut).takeIf { it.isNotBlank() }?.let { body += it }
                } else {
                    body += current
                }
            }
            val longestTilde = body.maxOfOrNull { b -> b.trimStart().takeWhile { it == '~' }.length } ?: 0
            val tildes = "~".repeat(maxOf(3, longestTilde + 1))
            val language = DETAILS_LANGUAGE + (if (startsOpen) "-open" else "") + ":" + percentEncode(summary)
            out += tildes + language
            while (body.isNotEmpty() && body.first().isBlank()) body.removeAt(0)
            out += body
            if (depth == 0) {
                out += tildes
                after?.takeIf { it.isNotBlank() }?.let { out += it.trimStart() }
            }
            i = k
        }
        return out.joinToString("\n")
    }

    /** A details fence's language read back: its summary and whether it starts open, or null for any other. */
    fun detailsOf(language: String?): Pair<String, Boolean>? {
        if (language == null || !language.startsWith(DETAILS_LANGUAGE)) return null
        val head = language.substringBefore(':')
        val open = when (head) {
            DETAILS_LANGUAGE -> false
            "$DETAILS_LANGUAGE-open" -> true
            else -> return null
        }
        return percentDecode(language.substringAfter(':', "")) to open
    }

    // ── Footnotes ──────────────────────────────────────────────────────────────────────────────────────────────────

    private val FOOTNOTE_DEF = Regex("""^ {0,3}\[\^([^\]\s]{1,40})]:[ \t]*(.*)$""")
    private val FOOTNOTE_REFS = Regex("""(?:\[\^[^\]\s]{1,40}](?!:))+""")
    private val FOOTNOTE_REF = Regex("""\[\^([^\]\s]{1,40})]""")
    private val MD_LINK = Regex("""\[([^\]]*)]\(\s*<?([^)\s>]+)>?(?:\s+"[^"]*")?\s*\)""")
    private val BARE_WEB = Regex("""(https?://[^\s<>()]+|mailto:[^\s<>()]+)""")
    private val SOURCES_LINE = Regex("""^(\s*[*_]{0,2}(?:Sources?|References?)[*_]{0,2}\s*:[*_]{0,2}\s*)(.+)$""", RegexOption.IGNORE_CASE)

    /** The footnote definitions in [markdown], by label, code left out. */
    fun scanFootnotes(markdown: String): Map<String, ReplySource> {
        if ("[^" !in markdown) return emptyMap()
        val found = LinkedHashMap<String, ReplySource>()
        forEachProseLine(markdown) { line ->
            FOOTNOTE_DEF.find(line)?.let { m -> found[m.groupValues[1]] = parseSource(m.groupValues[1], m.groupValues[2]) }
        }
        return found
    }

    /** One footnote's text: its link (or bare address), and what else it says (the site, usually). */
    fun parseSource(label: String, raw: String): ReplySource {
        var text = raw.trim()
        var url: String? = null
        var title = ""
        val link = MD_LINK.find(text)
        if (link != null) {
            url = link.groupValues[2]
            title = link.groupValues[1].trim()
            text = (text.substring(0, link.range.first) + text.substring(link.range.last + 1)).trim()
        } else {
            BARE_WEB.find(text)?.let { bare ->
                url = bare.value.trimEnd('.', ',', ';', ':')
                text = (text.substring(0, bare.range.first) + text.substring(bare.range.last + 1)).trim()
            }
        }
        val note = text.trim { it.isWhitespace() || it in "—–-:|,·" }.filterNot { it in "*_`" }.trim()
        if (title.isEmpty()) title = note
        val safeUrl = url?.takeIf { isWebUrl(it) }
        return ReplySource(
            label = label,
            title = title.ifEmpty { safeUrl?.let(::hostOf).orEmpty() },
            url = safeUrl,
            note = if (title == note) "" else note,
        )
    }

    /**
     * Footnotes as chips: each run of references (`.[^1][^2]`) becomes one chip naming its first source ("Example +1",
     * "Source" while its definition hasn't streamed in) that opens the list of them; the definitions themselves are
     * hidden. A `Sources:` line's links become pills named by their site.
     */
    fun footnoteChips(markdown: String): String {
        val hasRefs = "[^" in markdown
        val hasSourcesLine = markdown.contains("source", ignoreCase = true) || markdown.contains("reference", ignoreCase = true)
        if (!hasRefs && !hasSourcesLine) return markdown
        val sources = if (hasRefs) scanFootnotes(markdown) else emptyMap()
        val withoutDefinitions = if (hasRefs) mapProseBlocks(markdown) { block -> dropDefinitions(block) } else markdown
        val pills = if (hasSourcesLine) mapProseBlocks(withoutDefinitions) { block -> sourcesLinePills(block) } else withoutDefinitions
        if (!hasRefs) return pills
        return mapProse(pills, protectUrls = true) { prose ->
            FOOTNOTE_REFS.replace(prose) { run ->
                val labels = FOOTNOTE_REF.findAll(run.value).map { it.groupValues[1] }.toList().distinct()
                val first = sources[labels.first()]
                val name = first?.chipLabel ?: SOURCE_PLACEHOLDER
                val label = if (labels.size > 1) "$name +${labels.size - 1}" else name
                "[${escapeLinkText(label)}]($CITE${labels.joinToString(",") { percentEncode(it) }})"
            }
        }
    }

    /** What a footnote chip shows before its source is known; the app swaps in its own word. */
    const val SOURCE_PLACEHOLDER = "\u2060Source\u2060"

    private fun dropDefinitions(block: String): String {
        if ("[^" !in block) return block
        val out = ArrayList<String>()
        var inDefinition = false
        for (line in block.split('\n')) {
            if (FOOTNOTE_DEF.containsMatchIn(line)) {
                inDefinition = true
                continue
            }
            if (inDefinition && line.isNotBlank() && (line.startsWith("    ") || line.startsWith("\t"))) continue
            inDefinition = false
            out += line
        }
        return out.joinToString("\n")
    }

    private fun sourcesLinePills(block: String): String = block.split('\n').joinToString("\n") { line ->
        val m = SOURCES_LINE.find(line) ?: return@joinToString line
        val rest = m.groupValues[2]
        if ("http" !in rest) return@joinToString line
        val linked = MD_LINK.replace(rest) { link ->
            val url = link.groupValues[2]
            if (isWebUrl(url)) "[${escapeLinkText(hostOf(url))}]($PILL${link.groupValues[2]})" else link.value
        }
        val bare = replaceOutside(linked, MD_LINK) { gap ->
            BARE_WEB.replace(gap) { b ->
                val url = b.value.trimEnd('.', ',', ';', ':')
                val tail = b.value.substring(url.length)
                if (isWebUrl(url)) "[${escapeLinkText(hostOf(url))}]($PILL$url)$tail" else b.value
            }
        }
        m.groupValues[1] + bare
    }

    // ── URLs in code ───────────────────────────────────────────────────────────────────────────────────────────────

    private val LONE_URL = Regex("""^[A-Za-z][A-Za-z0-9+.-]*://\S+$""")

    /** Schemes never made tappable from code: they run script, reach into the device or another app's insides. */
    private val BLOCKED_SCHEMES = setOf("javascript", "vbscript", "data", "file", "content", "intent", "android-app", "blob", "about")

    /**
     * Where a URL written as code goes on a tap: a web address opens as one; another scheme first shows its address
     * through [CONFIRM]; one that could run script or reach into the device stays plain code (null).
     */
    fun codeUrlTarget(url: String): String? {
        val trimmed = trimUrl(url.trim())
        if (!LONE_URL.matches(trimmed) || trimmed.length > 2048) return null
        val scheme = trimmed.substringBefore(':').lowercase()
        return when {
            scheme == "http" || scheme == "https" -> if (hostOf(trimmed).isNotEmpty()) linkSafe(trimmed) else null
            scheme in BLOCKED_SCHEMES -> null
            else -> CONFIRM + percentEncode(trimmed)
        }
    }

    /**
     * A code span holding just an address (`` `https://example.com/file.zip` ``) becomes a link that still looks like
     * code, so it opens on a tap instead of a long press, copy and paste.
     */
    fun linkCodeUrls(markdown: String): String {
        if ("://" !in markdown || '`' !in markdown) return markdown
        return mapProseBlocks(markdown) { block ->
            if ("://" !in block || '`' !in block) return@mapProseBlocks block
            val links = linkRanges(block)
            val out = StringBuilder(block.length + 32)
            var from = 0
            for (span in codeSpans(block)) {
                if (links.any { span.first >= it.first && span.last <= it.last }) continue
                val ticks = block.substring(span.first).takeWhile { it == '`' }.length
                val inner = block.substring(span.first + ticks, span.last + 1 - ticks)
                val target = codeUrlTarget(inner) ?: continue
                out.append(block, from, span.first)
                out.append('[').append(block, span.first, span.last + 1).append("](").append(target).append(')')
                from = span.last + 1
            }
            out.append(block, from, block.length).toString()
        }
    }

    // ── @session references ────────────────────────────────────────────────────────────────────────────────────────

    private val SESSION_REF = Regex("""(?<![\w/])(?<!]\()@session:("[^"\n]+"|'[^'\n]+'|\S+)""")
    private val TRAILING = Regex("""[,.;:!?)\]}]+$""")

    /** An `@session:<profile>/<id>` reference read: the profile (null: none named) and the session id. */
    fun parseSessionRef(value: String): Pair<String?, String>? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        val slash = trimmed.indexOf('/')
        if (slash < 0) return null to trimmed
        val profile = trimmed.substring(0, slash).trim().ifEmpty { null }
        val id = trimmed.substring(slash + 1).trim()
        return if (id.isEmpty()) null to trimmed else profile to id
    }

    /**
     * Hermes Desktop's `@session:<profile>/<id>` references (`session_search` writes them) become chips that open that
     * chat, named by the start of its id. In code they are being talked about, so they stay as written.
     */
    fun linkSessionRefs(markdown: String): String {
        if ("@session:" !in markdown) return markdown
        return mapProse(markdown, protectUrls = true) { prose ->
            if ("@session:" !in prose) return@mapProse prose
            SESSION_REF.replace(prose) { m ->
                val raw = m.groupValues[1]
                val quoted = raw.length >= 2 && raw.first() == raw.last() && raw.first() in "\"'"
                val value = if (quoted) raw.substring(1, raw.length - 1) else raw.replace(TRAILING, "")
                val trailing = if (quoted) "" else raw.substring(value.length)
                val (_, id) = parseSessionRef(value) ?: return@replace m.value
                val label = if (id.length > 10) id.take(8) + "…" else id
                "[${escapeLinkText(label)}]($SESSION${percentEncode(value.trim())})$trailing"
            }
        }
    }

    // ── Obsidian ───────────────────────────────────────────────────────────────────────────────────────────────────

    private val WIKILINK = Regex("""!?\[\[([^\[\]\n|#^]+)((?:#\^?[^\[\]\n|]*)?)(?:\|([^\[\]\n]+))?]]""")
    private val BARE_OBSIDIAN = Regex("""<?(obsidian://[^\s<>)\]]+)>?""")

    /** The `obsidian://open` address of [note] (with `#Heading` when given) in [vault] (blank: none named). */
    fun obsidianUrl(note: String, heading: String = "", vault: String = ""): String {
        val file = note.trim() + heading
        val vaultPart = vault.trim().takeIf { it.isNotEmpty() }?.let { "vault=${percentEncode(it, keepSlash = false)}&" }.orEmpty()
        return "obsidian://open?${vaultPart}file=${percentEncode(file, keepSlash = false)}"
    }

    /** What an `obsidian://` address points at, by note name: its file's last part without `.md`, or its vault's name. */
    fun obsidianLabel(url: String): String {
        val query = url.substringAfter('?', "")
        val params = query.split('&').mapNotNull { part ->
            val key = part.substringBefore('=')
            val value = part.substringAfter('=', "")
            if (key.isEmpty()) null else key to percentDecode(value.replace('+', ' '))
        }.toMap()
        val file = params["file"] ?: params["path"]
            ?: url.removePrefix("obsidian://").substringBefore('?').takeIf { it.startsWith("vault/") }?.split('/')?.drop(2)?.joinToString("/")?.let(::percentDecode)
        val name = file?.substringAfterLast('/')?.removeSuffix(".md")?.substringBefore('#')?.trim()
        return name?.takeIf { it.isNotEmpty() } ?: params["vault"]?.takeIf { it.isNotBlank() } ?: "Obsidian"
    }

    /**
     * `[[Note]]`, `[[Note|label]]`, `[[Note#Heading]]` and `![[embed]]` become note chips that open the note in Obsidian
     * ([obsidianUrl]); a bare `obsidian://` address the agent wrote shows as its note's name instead of the address.
     */
    fun linkObsidian(markdown: String, vault: String): String {
        if ("[[" !in markdown && "obsidian://" !in markdown) return markdown
        return mapProse(markdown, protectUrls = false) { prose ->
            var text = prose
            if ("[[" in text) {
                text = WIKILINK.replace(text) { m ->
                    val note = m.groupValues[1].trim()
                    if (note.isEmpty()) return@replace m.value
                    val heading = m.groupValues[2]
                    val shown = m.groupValues[3].trim().ifEmpty {
                        note.substringAfterLast('/') + heading.removePrefix("#").takeIf { it.isNotBlank() }?.let { " › ${it.removePrefix("^")}" }.orEmpty()
                    }
                    "[${escapeLinkText(shown)}](${obsidianUrl(note, heading, vault)})"
                }
            }
            if ("obsidian://" in text) {
                text = replaceOutside(text, MD_LINK) { gap ->
                    BARE_OBSIDIAN.replace(gap) { m ->
                        val url = m.groupValues[1].replace(TRAILING, "")
                        val tail = m.groupValues[1].substring(url.length)
                        "[${escapeLinkText(obsidianLabel(url))}](${linkSafe(url)})$tail"
                    }
                }
            }
            text
        }
    }

    // ── The user's auto-link rules ─────────────────────────────────────────────────────────────────────────────────

    private const val MAX_RULE_TEXT = 60_000

    /** Rules whose pattern won't compile or whose target isn't `https://` are skipped. */
    fun applyLinkRules(markdown: String, rules: List<ReplyAutoLinkRule>): String {
        var text = markdown
        for (rule in rules) {
            if (!rule.url.startsWith("https://")) continue
            val pattern = runCatching { Regex(rule.pattern) }.getOrNull() ?: continue
            text = mapProse(text, protectUrls = true) { prose ->
                // A pattern that backtracks badly mustn't hold a huge reply up.
                if (prose.length > MAX_RULE_TEXT) return@mapProse prose
                pattern.replace(prose) { m ->
                    if (m.value.isEmpty() || '\n' in m.value) return@replace m.value
                    val url = fillTemplate(rule.url, m)
                    if (!url.startsWith("https://") || hostOf(url).isEmpty()) m.value
                    else "[${escapeLinkText(m.value)}](${linkSafe(url)})"
                }
            }
        }
        return text
    }

    /** [template] with `$0`…`$9` replaced by the match's groups, each made safe for an address. */
    fun fillTemplate(template: String, match: MatchResult): String = Regex("""\$(\d)""").replace(template) { g ->
        val index = g.groupValues[1].toInt()
        val value = (if (index < match.groups.size) match.groups[index]?.value else null).orEmpty()
        percentEncode(value, keepSlash = true)
    }

    // ── Helpers ────────────────────────────────────────────────────────────────────────────────────────────────────

    /** A host for [url], without `www.`; empty when there is none. */
    fun hostOf(url: String): String {
        val afterScheme = url.substringAfter("://", "")
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.substringAfterLast('@').substringBefore(':').removePrefix("www.").lowercase()
    }

    fun isWebUrl(url: String): Boolean {
        val scheme = url.substringBefore(':', "").lowercase()
        return (scheme == "http" || scheme == "https") && hostOf(url).isNotEmpty()
    }

    /** Sentence punctuation (CJK too) trailing an address is prose, not part of it. */
    fun trimUrl(url: String): String {
        var end = url.length
        while (end > 0) {
            val last = url[end - 1]
            val unbalanced = last == ')' && url.substring(0, end).count { it == '(' } < url.substring(0, end).count { it == ')' }
            if (last in ".,;:!?'\"。，、；：！？）】」』》>]}" || unbalanced) end-- else break
        }
        return url.substring(0, end)
    }

    /** [url] as a Markdown link destination can hold it: spaces, brackets and angle brackets escaped. */
    fun linkSafe(url: String): String = buildString {
        for (c in url) when (c) {
            ' ' -> append("%20")
            '(' -> append("%28")
            ')' -> append("%29")
            '<' -> append("%3C")
            '>' -> append("%3E")
            '\\' -> append("%5C")
            '`' -> append("%60")
            else -> append(c)
        }
    }

    fun escapeLinkText(text: String): String = buildString {
        for (c in text) {
            if (c in "[]\\`*_<>") append('\\')
            append(c)
        }
    }

    fun unescapeLinkText(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length && !text[i + 1].isLetterOrDigit()) {
                out.append(text[i + 1])
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    fun percentEncode(text: String, keepSlash: Boolean = false): String {
        val out = StringBuilder(text.length)
        for (byte in text.encodeToByteArray()) {
            val c = (byte.toInt() and 0xFF)
            val ch = c.toChar()
            if (ch.isAsciiUnreserved() || (keepSlash && ch == '/')) out.append(ch)
            else out.append('%').append(HEX[c shr 4]).append(HEX[c and 15])
        }
        return out.toString()
    }

    fun percentDecode(text: String): String {
        if ('%' !in text) return text
        val bytes = ArrayList<Byte>(text.length)
        var i = 0
        while (i < text.length) {
            val hex = if (text[i] == '%' && i + 2 <= text.lastIndex) text.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) {
                bytes += hex.toByte()
                i += 3
            } else {
                // Up to the next escape as is, so characters beyond one UTF-16 unit stay whole.
                val end = text.indexOf('%', i + 1).let { if (it < 0) text.length else it }
                text.substring(i, end).encodeToByteArray().forEach { bytes += it }
                i = end
            }
        }
        return bytes.toByteArray().decodeToString()
    }

    private const val HEX = "0123456789ABCDEF"

    private fun Char.isAsciiUnreserved() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this in "-._~"
}

/** One source a reply cites: a footnote's [label], its [title], where it [url] points (web only) and a [note] (the site). */
@Immutable
data class ReplySource(val label: String, val title: String, val url: String?, val note: String = "") {
    val host: String get() = url?.let(ReplyMarkdown::hostOf).orEmpty()

    /** What a chip says for it: a short site name when the footnote gives one, else the host, else its title. */
    val chipLabel: String
        get() {
            val shortNote = note.trim().takeIf { it.isNotEmpty() && it.length <= 40 && "http" !in it }
            return shortNote ?: host.ifEmpty { title.take(40) }.ifEmpty { "Source $label" }
        }
}

// ── Fences and prose ───────────────────────────────────────────────────────────────────────────────────────────────

/** A fence line: [indent], its [marker] character repeated [length] times, then [rest] (whose trimmed form is [info]). */
internal class Fence(val indent: String, val marker: Char, val length: Int, val rest: String) {
    val info: String get() = rest.trim()

    /** Whether [line] closes this fence: the same character, at least as many, nothing after. */
    fun closes(line: String): Boolean {
        val f = any(line) ?: return false
        return f.marker == marker && f.length >= length && f.info.isEmpty()
    }

    /** The index of the line after [start] that closes this fence, or null when it runs to the end. */
    fun closeAfter(lines: List<String>, start: Int): Int? {
        for (j in start + 1 until lines.size) if (closes(lines[j])) return j
        return null
    }

    companion object {
        private val LINE = Regex("""^(\s*)(`{3,}|~{3,})(.*)$""")

        /** Any fence line, opening or closing, at any indent (a fence inside a list item sits further in). */
        fun any(line: String): Fence? {
            val m = LINE.find(line) ?: return null
            val run = m.groupValues[2]
            return Fence(m.groupValues[1], run[0], run.length, m.groupValues[3])
        }

        /** A line that can open a fence: CommonMark keeps backticks out of a backtick fence's info. */
        fun open(line: String): Fence? = any(line)?.takeIf { !(it.marker == '`' && '`' in it.rest) }
    }
}

/** [markdown] with each run of lines outside fenced code passed through [transform]; the fences stay as written. */
internal fun mapProseBlocks(markdown: String, transform: (String) -> String): String {
    val lines = markdown.split('\n')
    val parts = ArrayList<String>()
    val prose = ArrayList<String>()
    fun flush() {
        if (prose.isEmpty()) return
        parts += transform(prose.joinToString("\n"))
        prose.clear()
    }
    var i = 0
    while (i < lines.size) {
        val fence = Fence.open(lines[i])
        if (fence == null) {
            prose += lines[i]
            i++
            continue
        }
        flush()
        val end = fence.closeAfter(lines, i) ?: lines.lastIndex
        parts += lines.subList(i, end + 1).joinToString("\n")
        i = end + 1
    }
    flush()
    return parts.joinToString("\n")
}

/** Each prose line of [markdown] (outside fenced code), in order. */
internal fun forEachProseLine(markdown: String, action: (String) -> Unit) {
    val lines = markdown.split('\n')
    var i = 0
    while (i < lines.size) {
        val fence = Fence.open(lines[i])
        if (fence == null) {
            action(lines[i])
            i++
        } else {
            i = (fence.closeAfter(lines, i) ?: lines.size) + 1
        }
    }
}

/**
 * [markdown] with the prose between its code (fences and code spans) and its links passed through [transform].
 * [protectUrls] also keeps bare `scheme://` addresses whole.
 */
internal fun mapProse(markdown: String, protectUrls: Boolean, protectLinks: Boolean = true, transform: (String) -> String): String = mapProseBlocks(markdown) { block ->
    val kept = protectedRanges(block, protectUrls, protectLinks)
    if (kept.isEmpty()) return@mapProseBlocks transform(block)
    val out = StringBuilder(block.length + 32)
    var from = 0
    for (range in kept) {
        if (range.first > from) out.append(transform(block.substring(from, range.first)))
        out.append(block, range.first, range.last + 1)
        from = range.last + 1
    }
    if (from < block.length) out.append(transform(block.substring(from)))
    out.toString()
}

/** [text] with the parts outside [pattern]'s matches passed through [transform]. */
internal fun replaceOutside(text: String, pattern: Regex, transform: (String) -> String): String {
    val out = StringBuilder(text.length)
    var from = 0
    for (m in pattern.findAll(text)) {
        out.append(transform(text.substring(from, m.range.first)))
        out.append(m.value)
        from = m.range.last + 1
    }
    out.append(transform(text.substring(from)))
    return out.toString()
}

// Possessive (`++`, `*+`): with plain greedy loops Java's regex engine recursed once per character of a link's text
// or address, so one line of about 5,000 characters after a `[` (minified JSON, a long link) threw StackOverflowError
// on desktop and crashed the reply. Each loop's two alternatives start with different characters and neither can
// start what follows the loop, so giving characters back never found a match this form misses (300,000 random
// strings matched the same, scratch merge/probe/LinkRegexFix.java).
private val LINK_OR_IMAGE = Regex("""!?\[(?:[^\[\]\n]++|\[[^\[\]\n]*+])*+]\((?:[^()\s]++|\([^()\s]*+\))*+(?:\s+"[^"\n]*")?\)""")
private val AUTOLINK = Regex("""<[A-Za-z][A-Za-z0-9+.-]{1,31}:[^\s<>]*>""")
private val BARE_URL = Regex("""(?<![A-Za-z0-9])[A-Za-z][A-Za-z0-9+.-]*://[^\s<>]+""")
private val HTML_COMMENT = Regex("""<!--[\s\S]*?-->""")

/** Code spans in [block], each from its opening backticks to its closing ones. */
internal fun codeSpans(block: String): List<IntRange> {
    if ('`' !in block) return emptyList()
    val spans = ArrayList<IntRange>()
    var i = 0
    while (i < block.length) {
        if (block[i] != '`' || (i > 0 && block[i - 1] == '\\')) {
            i++
            continue
        }
        val run = backtickRun(block, i)
        var j = i + run
        var close = -1
        while (j < block.length) {
            if (block[j] == '`') {
                val other = backtickRun(block, j)
                if (other == run) {
                    close = j
                    break
                }
                j += other
            } else j++
        }
        if (close < 0) {
            i += run
            continue
        }
        spans += i until close + run
        i = close + run
    }
    return spans
}

/** How many backticks in a row start at [at] in [block], counted in place (a substring per backtick copied the rest of
 * a long reply each time). */
private fun backtickRun(block: String, at: Int): Int {
    var k = at
    while (k < block.length && block[k] == '`') k++
    return k - at
}

/** Links, images and autolinks in [block] (a link whose text is a code span included). */
internal fun linkRanges(block: String): List<IntRange> =
    (LINK_OR_IMAGE.findAll(block) + AUTOLINK.findAll(block)).map { it.range }.toList()

/** The parts of [block] the passes must not rewrite, sorted and merged: code spans, links, comments, maybe bare URLs. */
internal fun protectedRanges(block: String, protectUrls: Boolean, protectLinks: Boolean = true): List<IntRange> {
    val all = ArrayList<IntRange>()
    all += codeSpans(block)
    if (protectLinks) all += linkRanges(block)
    if ("<!--" in block) all += HTML_COMMENT.findAll(block).map { it.range }
    if (protectUrls && "://" in block) all += BARE_URL.findAll(block).map { it.range }
    if (all.isEmpty()) return all
    all.sortBy { it.first }
    val merged = ArrayList<IntRange>()
    for (r in all) {
        val last = merged.lastOrNull()
        if (last != null && r.first <= last.last + 1) merged[merged.lastIndex] = last.first..maxOf(last.last, r.last)
        else merged += r
    }
    return merged
}
