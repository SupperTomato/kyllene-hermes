package dev.hermeskotlin.core.messages4

/**
 * One-time codes in text the agent would read (R3-32-5): found and masked on the phone before any of it reaches the
 * gateway. A 4 to 8 digit number (also written `482 913`, `482-913` or `4 8 2 9 1 3`) counts as a code when a code
 * word (OTP, code, verification, passcode, PIN, sign-in… in the app's seven languages) stands within 60 characters of
 * it. Amounts, dates, times, card and account endings, years and long numbers are left alone; when in doubt the number
 * is masked, since hiding a harmless number is better than showing a real code. After Phone-Senses'
 * `kinward_core/parsers/otp.py` (MIT, LSUDOKO/Phone-Senses @075efe6).
 */
object Messages4Otp {
    /** What a masked code reads as. */
    const val MASK = "[code hidden]"

    private const val WINDOW = 60

    private val KEYWORDS = Regex(
        "\\b(?:otp|one[\\s-]?time|passcode|pass\\s?code|verification|verify|code|pin|2fa|mfa|tan|security\\s+key|" +
            "login\\s+key|auth(?:entication)?|log\\s?-?in|sign\\s?-?in)\\b" +
            // German, French, Spanish, Portuguese, Hungarian: code words with letters \b doesn't frame.
            "|bestätigung|einmal|kennwort|vérification|vérifier|código|verificación|verificação|kód|ellenőrző|jelszó" +
            // Chinese.
            "|验证码|校验码|动态码|动态密码|安全码|登录码|密码|验证",
        RegexOption.IGNORE_CASE,
    )

    /** A standalone code: 4-8 digits, `482 913` / `482-913`, or `4 8 2 9 1 3`, not glued to letters or digits. */
    private val CANDIDATE = Regex("(?<![\\p{L}\\p{N}_])(\\d{4,8}|\\d{3}[ -]\\d{3}|\\d(?: \\d){3,7})(?![\\p{L}\\p{N}_])")
    private val CURRENCY_BEFORE = Regex("(?:rs\\.?|inr|₹|\\$|€|£|¥|usd|eur|gbp|huf|ft|r\\$|amount|amt|total)\\s*$", RegexOption.IGNORE_CASE)
    private val CURRENCY_AFTER = Regex("^\\s*(?:€|£|\\$|ft|huf|eur|usd|gbp|元|円|kr)", RegexOption.IGNORE_CASE)
    private val ACCOUNT_BEFORE = Regex(
        "(?:ending(?:\\s+(?:with|in))?|a/?c(?:\\s*no\\.?)?|acct|account(?:\\s*no\\.?)?|card(?:\\s*no\\.?)?|endet auf|se termine par|terminada en|final)\\s*[:#.]?\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val POSTAL_BEFORE = Regex("(?:pin\\s?code|pincode|postal\\s+code|zip(?:\\s+code)?|plz|postleitzahl|code postal|cep)\\s*[:#.]?\\s*$", RegexOption.IGNORE_CASE)
    private val POSTAL_WORD = Regex("(?:pincode|postal\\s+code|zip(?:\\s+code)?|plz|postleitzahl|code postal|cep)\\s*[:#.]?\\s*$", RegexOption.IGNORE_CASE)
    private val ADDRESS_NEAR = Regex("\\b(?:deliver\\w*|address|ship\\w*|courier|parcel|city|street|road|location)\\b", RegexOption.IGNORE_CASE)
    private val MONTH_BEFORE = Regex("\\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?,?\\s*$", RegexOption.IGNORE_CASE)

    private fun isCodeAt(text: String, start: Int, end: Int): Boolean {
        val before = text.substring(maxOf(0, start - WINDOW), start)
        val after = text.substring(end, minOf(text.length, end + WINDOW))
        if (!KEYWORDS.containsMatchIn(before) && !KEYWORDS.containsMatchIn(after)) return false
        if (CURRENCY_BEFORE.containsMatchIn(text.substring(maxOf(0, start - 8), start))) return false
        if (CURRENCY_AFTER.containsMatchIn(text.substring(end, minOf(text.length, end + 6)))) return false
        val near = text.substring(maxOf(0, start - 20), start)
        val digits = text.substring(start, end).filter { it.isDigit() }
        if (digits.length == 4 && ACCOUNT_BEFORE.containsMatchIn(near)) return false
        if (digits.length in 4..6 && POSTAL_BEFORE.containsMatchIn(near) &&
            (POSTAL_WORD.containsMatchIn(near) || ADDRESS_NEAR.containsMatchIn(text.substring(maxOf(0, start - WINDOW), minOf(text.length, end + WINDOW))))
        ) return false
        if (digits.length == 4 && (digits.startsWith("19") || digits.startsWith("20")) && MONTH_BEFORE.containsMatchIn(near)) return false
        // Part of a date, a time, a decimal or a grouped number: 08/11/2026, 14:02, 1,250.50, 1800-000-0001.
        if (start >= 2 && text[start - 1] in "/:.,-" && text[start - 2].isDigit()) return false
        if (end + 1 < text.length && text[end] in "/:.,-" && text[end + 1].isDigit()) return false
        return true
    }

    /** The codes in [text], digits only, in order. */
    fun find(text: String?): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        return CANDIDATE.findAll(text).filter { m -> m.groups[1]?.range?.let { isCodeAt(text, it.first, it.last + 1) } == true }
            .map { m -> m.groupValues[1].filter { it.isDigit() } }
            .toList()
    }

    /** [text] with every code replaced by [MASK]. */
    fun mask(text: String): String {
        if (text.isEmpty()) return text
        val out = StringBuilder()
        var last = 0
        for (m in CANDIDATE.findAll(text)) {
            val range = m.groups[1]?.range ?: continue
            if (!isCodeAt(text, range.first, range.last + 1)) continue
            out.append(text, last, range.first).append(MASK)
            last = range.last + 1
        }
        if (last == 0) return text
        out.append(text, last, text.length)
        return out.toString()
    }

    /** Whether [text] holds a code. */
    fun hasCode(text: String?): Boolean = find(text).isNotEmpty()
}
