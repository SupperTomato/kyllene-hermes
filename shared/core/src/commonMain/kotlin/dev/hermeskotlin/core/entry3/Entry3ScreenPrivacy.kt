package dev.hermeskotlin.core.entry3

/**
 * What the assistant may send of a screen (R3-14-3): password fields are skipped with everything under them, short
 * numbers are masked where the line or the one above speaks of a code (2FA, bank and portal codes), lines repeated one
 * after another go once, and the whole is capped. After hermes-mobile-build's AssistTextExtractor (Apache-2.0).
 */
object Entry3ScreenPrivacy {
    /**
     * Cap on the screen's text: a dense page runs to thousands of characters, and a prompt isn't free. The same as the
     * assistant panel's own cap (ScreenContext.MAX_TEXT_CHARS in shared/ui), so screen privacy, on by default, hides
     * passwords and codes without also cutting what the panel reads of a long page (the source app's 4,000 would have
     * left Summarize a fifth of what it reads today).
     */
    const val MAX_CHARS = 20_000

    private val CODE_CONTEXT = Regex(
        "verification|verify|one[- ]?time|\\botp\\b|\\b2fa\\b|passcode|pass code|security code|auth(?:entication)? code|" +
            "login code|sign[- ]?in code|confirmation code|\\bpin\\b|\\btan\\b|code is|your code|code:",
        RegexOption.IGNORE_CASE,
    )

    /** A short run of digits (optionally split once by a space or dash, as \"123 456\"): the code itself. */
    private val DIGIT_CODE = Regex("\\b\\d{3,4}[ -]\\d{3,4}\\b|\\b\\d{4,8}\\b")

    /** Autofill hints and input types that mark a password field (Android's View.AUTOFILL_HINT_PASSWORD and the like). */
    private val PASSWORD_HINTS = setOf("password", "newpassword", "currentpassword", "new-password", "current-password", "pin", "otp", "smsotpcode")

    /** Whether a view whose autofill hints are [hints] holds a secret: it and its subtree are left out. */
    fun isSecret(hints: Array<String>?): Boolean = hints?.any { it.lowercase().replace("_", "") in PASSWORD_HINTS } == true

    /**
     * Android's InputType: a text password, a visible password, a web password or a number password. The class bits
     * (TYPE_CLASS_TEXT 1, TYPE_CLASS_NUMBER 2) with the variations TEXT_PASSWORD 0x80, VISIBLE_PASSWORD 0x90,
     * WEB_PASSWORD 0xe0, NUMBER_PASSWORD 0x10.
     */
    fun isPasswordInput(inputType: Int): Boolean {
        val cls = inputType and 0x0f
        val variation = inputType and 0xff0
        return (cls == 1 && (variation == 0x80 || variation == 0x90 || variation == 0xe0)) || (cls == 2 && variation == 0x10)
    }

    /** [line] with its codes masked when it or [previous] (the line above) speaks of one. */
    fun maskCodes(line: String, previous: String?): String {
        if (line.isEmpty()) return line
        val context = CODE_CONTEXT.containsMatchIn(line) || (previous != null && CODE_CONTEXT.containsMatchIn(previous))
        if (!context) return line
        return DIGIT_CODE.replace(line) { match -> match.value.map { if (it.isDigit()) '•' else it }.joinToString("") }
    }

    /**
     * [lines] as they may be sent, each masked against the line above as it was on screen, blank ones and ones repeating the
     * line before dropped, until [maxChars] (with the newlines between them) is reached.
     */
    fun clean(lines: List<String>, maxChars: Int = MAX_CHARS): List<String> = cleanBy(lines, { it }, { _, text -> text }, maxChars)

    /** [clean] for items that carry their text ([text]) with more (where it sits on screen); [with] gives one its new text. */
    fun <T> cleanBy(items: List<T>, text: (T) -> String, with: (T, String) -> T, maxChars: Int = MAX_CHARS): List<T> {
        val out = ArrayList<T>()
        var used = 0
        var previousRaw: String? = null
        var previousKept: String? = null
        for (item in items) {
            val trimmed = text(item).trim()
            val line = maskCodes(trimmed, previousRaw)
            previousRaw = trimmed
            if (line.isEmpty() || line == previousKept) continue
            val cost = line.length + if (out.isEmpty()) 0 else 1
            if (used + cost > maxChars) {
                // The rest of a line that would cross the cap, cut short, when there's room for a useful part of it.
                val room = maxChars - used - (if (out.isEmpty()) 0 else 1)
                if (room >= MIN_TAIL) out += with(item, line.take(room - 1) + "…")
                break
            }
            out += with(item, line)
            used += cost
            previousKept = line
        }
        return out
    }

    private const val MIN_TAIL = 40
}
