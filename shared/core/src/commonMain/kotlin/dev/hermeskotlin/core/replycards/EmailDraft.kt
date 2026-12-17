package dev.hermeskotlin.core.replycards

/**
 * An email the agent drafted in a reply: a ```email (or ```mail / ```eml) block, or a plain block that starts with
 * `To:` and has a `Subject:` among its header lines. Headers until the first blank line, then the body. The app never
 * sends it: Send hands it to the mail app filled in ([mailto]).
 */
data class EmailDraft(val to: List<String>, val cc: List<String>, val bcc: List<String>, val subject: String, val body: String) {
    /** Everything as text, for Copy. */
    fun asText(): String = buildString {
        if (to.isNotEmpty()) append("To: ").append(to.joinToString(", ")).append('\n')
        if (cc.isNotEmpty()) append("Cc: ").append(cc.joinToString(", ")).append('\n')
        if (bcc.isNotEmpty()) append("Bcc: ").append(bcc.joinToString(", ")).append('\n')
        append("Subject: ").append(subject).append("\n\n").append(body)
    }

    /** A `mailto:` address with every field filled in (RFC 6068), for the mail app. */
    fun mailto(): String = buildString {
        append("mailto:").append(to.joinToString(",") { encode(it, keepAt = true) })
        val params = listOfNotNull(
            cc.takeIf { it.isNotEmpty() }?.let { "cc=" + it.joinToString(",") { a -> encode(a, keepAt = true) } },
            bcc.takeIf { it.isNotEmpty() }?.let { "bcc=" + it.joinToString(",") { a -> encode(a, keepAt = true) } },
            subject.takeIf { it.isNotEmpty() }?.let { "subject=" + encode(it) },
            body.takeIf { it.isNotEmpty() }?.let { "body=" + encode(it.replace("\r\n", "\n").replace("\n", "\r\n")) },
        )
        if (params.isNotEmpty()) append('?').append(params.joinToString("&"))
    }

    companion object {
        const val MAX_SOURCE = 40_000
        private val LANGUAGES = setOf("email", "mail", "eml")

        fun parse(language: String?, code: String): EmailDraft? {
            val lang = language?.lowercase()?.trim().orEmpty()
            if (code.length > MAX_SOURCE) return null
            val explicit = lang in LANGUAGES
            if (!explicit && lang !in setOf("", "text", "txt", "plaintext")) return null
            val lines = code.replace("\r\n", "\n").lines()
            var i = 0
            while (i < lines.size && lines[i].isBlank()) i++
            val to = ArrayList<String>()
            val cc = ArrayList<String>()
            val bcc = ArrayList<String>()
            var subject: String? = null
            var headers = 0
            while (i < lines.size && lines[i].isNotBlank()) {
                val line = lines[i]
                val colon = line.indexOf(':')
                if (colon <= 0 || colon > 12) break
                val value = line.substring(colon + 1).trim()
                when (line.substring(0, colon).trim().lowercase()) {
                    "to" -> to += addresses(value)
                    "cc" -> cc += addresses(value)
                    "bcc" -> bcc += addresses(value)
                    "subject" -> subject = value
                    "from", "reply-to", "date" -> Unit
                    else -> break
                }
                headers++
                i++
            }
            if (headers == 0 || subject == null) return null
            // A plain block must start with To: to be taken for an email.
            if (!explicit && (to.isEmpty() || !lines.first { it.isNotBlank() }.trim().lowercase().startsWith("to:"))) return null
            val body = lines.drop(i).joinToString("\n").trim()
            return EmailDraft(to, cc, bcc, subject.orEmpty(), body)
        }

        /** `Ann <ann@x.org>, bob@y.org` as its addresses; a name without an address is dropped. */
        fun addresses(value: String): List<String> = value.split(',', ';').mapNotNull { part ->
            val p = part.trim()
            val inner = if ('<' in p && p.endsWith(">")) p.substringAfterLast('<').dropLast(1).trim() else p
            inner.takeIf { '@' in it && ' ' !in it && it.length <= 254 }
        }

        private fun encode(text: String, keepAt: Boolean = false): String = buildString {
            for (b in text.encodeToByteArray()) {
                val c = b.toInt().toChar()
                if (b >= 0 && (c.isLetterOrDigit() || c in "-_.~" || keepAt && c == '@')) append(c)
                else append('%').append(((b.toInt() and 0xff) or 0x100).toString(16).substring(1).uppercase())
            }
        }
    }
}
