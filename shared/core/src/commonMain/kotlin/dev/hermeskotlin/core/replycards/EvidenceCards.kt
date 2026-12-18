package dev.hermeskotlin.core.replycards

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Evidence a reply shows for what it says (round 4, replies4): ```source-card (a cited page: title, address,
 * publisher, date, the quoted words and a note) and ```quote-whatsapp / quote-discord / quote-telegram / quote-slack /
 * quote-sms / quote-signal / quote-message / quote-email / quote-file (a quoted message with who sent it, where and
 * when). Either is JSON or `key: value` lines, the text running on to the end. Everything is read from the block
 * itself: nothing is fetched (an email shows its snippet, never the original), and anything malformed is null, so the
 * block stays code.
 */
sealed interface EvidenceCard {
    data class Source(
        val title: String,
        val url: String?,
        val publisher: String,
        val date: String,
        val quote: String,
        val note: String,
    ) {
        /** The address's host without `www.`, or empty. */
        val host: String get() = url?.substringAfter("://")?.substringBefore('/')?.substringBefore('?')?.substringAfterLast('@')?.substringBefore(':')?.removePrefix("www.").orEmpty()
    }

    data class Sources(val sources: List<Source>) : EvidenceCard

    enum class Kind { WhatsApp, Discord, Telegram, Slack, Sms, Signal, Message, Email, File }

    data class Quote(
        val kind: Kind,
        val sender: String,
        /** The chat, channel or group; an email's mailbox or list; a file's path. */
        val place: String,
        val time: String,
        val text: String,
        /** An email's subject. */
        val subject: String = "",
        /** A file quote's line or lines (`12`, `12-18`). */
        val lines: String = "",
        /** Where the original is, when the block gave a web address. */
        val url: String? = null,
    ) : EvidenceCard
}

object EvidenceCards {
    const val MAX_SOURCE = 16_000
    private const val MAX_SOURCES = 20
    private const val MAX_FIELD = 600
    private const val MAX_TEXT = 6_000
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    val SOURCE_LANGUAGES = setOf("source-card", "source-cards", "sources", "citation", "citations")
    private val QUOTE_KINDS = mapOf(
        "quote-whatsapp" to EvidenceCard.Kind.WhatsApp,
        "quote-discord" to EvidenceCard.Kind.Discord,
        "quote-telegram" to EvidenceCard.Kind.Telegram,
        "quote-slack" to EvidenceCard.Kind.Slack,
        "quote-sms" to EvidenceCard.Kind.Sms,
        "quote-imessage" to EvidenceCard.Kind.Sms,
        "quote-signal" to EvidenceCard.Kind.Signal,
        "quote-message" to EvidenceCard.Kind.Message,
        "quote-chat" to EvidenceCard.Kind.Message,
        "quote-email" to EvidenceCard.Kind.Email,
        "quote-mail" to EvidenceCard.Kind.Email,
        "quote-file" to EvidenceCard.Kind.File,
    )

    /** The languages drawn here. */
    val LANGUAGES: Set<String> = SOURCE_LANGUAGES + QUOTE_KINDS.keys

    /** The card a fence of [language] holding [code] describes, or null (it stays code). */
    fun parse(language: String?, code: String): EvidenceCard? {
        val lang = language?.lowercase()?.trim() ?: return null
        if (lang !in LANGUAGES || code.isBlank() || code.length > MAX_SOURCE) return null
        return runCatching {
            if (lang in SOURCE_LANGUAGES) sources(code) else QUOTE_KINDS[lang]?.let { quote(it, code) }
        }.getOrNull()
    }

    // ── Sources ──────────────────────────────────────────────────────────────────────────────────────────────────

    private val SOURCE_KEYS = mapOf(
        "title" to "title", "name" to "title", "headline" to "title",
        "url" to "url", "link" to "url", "href" to "url", "source" to "publisher",
        "publisher" to "publisher", "site" to "publisher", "outlet" to "publisher", "author" to "publisher", "by" to "publisher",
        "date" to "date", "published" to "date", "updated" to "date", "accessed" to "date",
        "quote" to "quote", "excerpt" to "quote", "snippet" to "quote", "text" to "quote",
        "note" to "note", "why" to "note", "comment" to "note", "relevance" to "note",
    )

    private fun sources(code: String): EvidenceCard.Sources? {
        val trimmed = code.trim()
        val items: List<Map<String, String>> = when {
            trimmed.startsWith("[") -> (json.parseToJsonElement(trimmed) as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::fields) } ?: return null
            trimmed.startsWith("{") -> {
                val obj = json.parseToJsonElement(trimmed) as? JsonObject ?: return null
                val list = (obj["sources"] ?: obj["citations"] ?: obj["items"]) as? JsonArray
                list?.mapNotNull { (it as? JsonObject)?.let(::fields) } ?: listOf(fields(obj))
            }
            // Lines, one source after another, separated by a blank line or `---`.
            else -> sourceBlocks(trimmed).map { lines(it, SOURCE_KEYS, textKey = "quote", textRunsToEnd = false) }
        }
        val sources = items.take(MAX_SOURCES).mapNotNull { m ->
            val key = { k: String -> m.entries.firstOrNull { SOURCE_KEYS[it.key] == k }?.value.orEmpty().trim() }
            val url = webUrl(key("url"))
            val title = key("title").take(MAX_FIELD)
            if (title.isEmpty() && url == null) return@mapNotNull null
            EvidenceCard.Source(
                title = title,
                url = url,
                publisher = key("publisher").take(MAX_FIELD),
                date = key("date").take(80),
                quote = key("quote").take(MAX_TEXT).trim().trim('"', '“', '”').trim(),
                note = key("note").take(MAX_FIELD),
            )
        }
        return if (sources.isEmpty()) null else EvidenceCard.Sources(sources)
    }

    /** Sources written as lines, one after another: a blank line or a `---` line between two. */
    private fun sourceBlocks(text: String): List<String> {
        val blocks = ArrayList<String>()
        val current = ArrayList<String>()
        for (line in text.lines()) {
            val t = line.trim()
            if (t.isEmpty() || (t.length >= 3 && t.all { it == '-' })) {
                if (current.isNotEmpty()) blocks += current.joinToString("\n")
                current.clear()
            } else {
                current += line
            }
        }
        if (current.isNotEmpty()) blocks += current.joinToString("\n")
        return blocks
    }

    // ── Quotes ───────────────────────────────────────────────────────────────────────────────────────────────────

    private val QUOTE_KEYS = mapOf(
        "sender" to "sender", "from" to "sender", "author" to "sender", "name" to "sender", "user" to "sender", "who" to "sender",
        "chat" to "place", "channel" to "place", "group" to "place", "server" to "place", "room" to "place", "thread" to "place",
        "to" to "place", "file" to "place", "path" to "place", "mailbox" to "place",
        "time" to "time", "date" to "time", "timestamp" to "time", "sent" to "time", "at" to "time", "when" to "time",
        "text" to "text", "message" to "text", "body" to "text", "snippet" to "text", "quote" to "text", "content" to "text",
        "subject" to "subject", "title" to "subject",
        "line" to "lines", "lines" to "lines",
        "url" to "url", "link" to "url",
    )

    private fun quote(kind: EvidenceCard.Kind, code: String): EvidenceCard.Quote? {
        val trimmed = code.trim()
        val m = if (trimmed.startsWith("{")) fields(json.parseToJsonElement(trimmed) as? JsonObject ?: return null)
        else lines(trimmed, QUOTE_KEYS, textKey = "text")
        val key = { k: String -> m.entries.firstOrNull { QUOTE_KEYS[it.key] == k }?.value.orEmpty() }
        val text = key("text").trimEnd().trimStart('\n').take(MAX_TEXT)
        if (text.isBlank()) return null
        return EvidenceCard.Quote(
            kind = kind,
            sender = key("sender").trim().take(MAX_FIELD),
            place = key("place").trim().take(MAX_FIELD),
            time = key("time").trim().take(80),
            text = if (kind == EvidenceCard.Kind.File) text else text.trim(),
            subject = key("subject").trim().take(MAX_FIELD),
            lines = key("lines").trim().take(40),
            url = webUrl(key("url").trim()),
        )
    }

    // ── Reading ──────────────────────────────────────────────────────────────────────────────────────────────────

    /** An object's fields as text: strings as they are, numbers and booleans written out, the rest left out. */
    private fun fields(obj: JsonObject): Map<String, String> = buildMap {
        for ((k, v) in obj) {
            val value = text(v) ?: continue
            put(k.lowercase().trim(), value)
        }
    }

    private fun text(v: JsonElement): String? = when (v) {
        is JsonPrimitive -> v.contentOrNull
        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.takeIf { it.isNotEmpty() }?.joinToString("\n")
        else -> null
    }

    /**
     * `key: value` lines, keys from [known] only (any case). Once [textKey] (or a key that means it) starts, every
     * line after it is its text, so a quoted message can hold colons of its own (with [textRunsToEnd] off, up to the
     * next known key); a line that isn't a known key and comes before it starts the text too.
     */
    private fun lines(block: String, known: Map<String, String>, textKey: String, textRunsToEnd: Boolean = true): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val text = StringBuilder()
        var inText = false
        for (line in block.lines()) {
            val colon = line.indexOf(':')
            val key = if (colon in 1..24) line.substring(0, colon).trim().lowercase() else null
            val meaning = key?.let { known[it] }
            if (inText) {
                // A source's quote ends at its next field (`note:`); a message's text runs to the end.
                if (textRunsToEnd || meaning == null || meaning == textKey) {
                    text.append('\n').append(line)
                    continue
                }
                inText = false
            }
            when {
                meaning == textKey -> {
                    inText = true
                    text.append(line.substring(colon + 1).trimStart())
                    out[key.orEmpty()] = ""
                }
                // The first colon ends the key: `url: https://…` and `time: 14:05` keep theirs in the value.
                meaning != null -> out[key.orEmpty()] = line.substring(colon + 1).trim()
                line.isBlank() && text.isEmpty() -> Unit
                else -> {
                    // Free text before any text key: the quote itself.
                    inText = true
                    text.append(line)
                    out[textKey] = ""
                }
            }
        }
        if (text.isNotEmpty()) {
            val textEntry = out.keys.firstOrNull { known[it] == textKey } ?: textKey
            out[textEntry] = text.toString()
        }
        return out
    }

    /** [raw] when it is an `http(s)://` address with a host, else null: no other scheme is ever opened from a card. */
    fun webUrl(raw: String): String? {
        val url = raw.trim().trim('<', '>')
        if (url.length > 2048 || url.any { it.isWhitespace() }) return null
        val scheme = url.substringBefore("://", "").lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        return if (host.isEmpty()) null else url
    }
}
