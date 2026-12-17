package dev.hermeskotlin.core.skilltools

/**
 * What the guided skill form asks: when Hermes should use the routine, its steps as actions (what to do, never the
 * values typed), what proves it's done, and when to stop and ask. Built into a SKILL.md by [SkillDraft.build].
 *
 * The checks follow the training-mode plugin's (MIT, Jadencreatescode/hermes-mobile-community
 * plugins/training-mode/dashboard/plugin_api.py): a draft holding a secret, a code or a raw value is refused, since a
 * skill is plain text the agent reads into every chat that loads it.
 */
data class SkillAnswers(
    val name: String,
    val whenToUse: String,
    val steps: List<String>,
    val doneWhen: String,
    val askWhen: String,
)

/** Which answer a problem is in: a field, or a step by its 1-based number. */
sealed interface SkillAnswerField {
    data object Name : SkillAnswerField
    data object WhenToUse : SkillAnswerField
    data class Step(val number: Int) : SkillAnswerField
    data object DoneWhen : SkillAnswerField
    data object AskWhen : SkillAnswerField
}

enum class SkillProblemKind {
    /** Empty where something is needed (no steps, no "when"). */
    Missing,
    /** Not a skill name Hermes accepts (lowercase letters, digits, `-` and `_`, up to 64). */
    BadName,
    /** A password, key, token, code or the like, or a field that would hold one. */
    Secret,
    /** A value to type in (`type "…"`, `KEY=value`, a long number) rather than what it stands for. */
    RawValue,
    /** Too long for the form (a step over 300 characters, more than [SkillDraft.MAX_STEPS] steps). */
    TooLong,
}

data class SkillProblem(val field: SkillAnswerField, val kind: SkillProblemKind)

object SkillDraft {
    const val MAX_STEPS = 30
    private const val MAX_STEP = 300
    private const val MAX_TEXT = 1500

    private val nameRe = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")
    private val secretWords = Regex(
        """password|passphrase|passcode|verification code|authentication code|security code|access code|recovery code|one.?time (?:code|password)|\botp\b|\b2fa\b|\bmfa\b|\bpin\b|credential|api.?key|access key|\btokens?\b|secret|private key|cookie|session id|card number|account number|routing number|social security|\biban\b|\bcvv\b|\bcvc\b""",
        RegexOption.IGNORE_CASE,
    )
    private val rawSecret = Regex(
        """(?:sk|gh[ops]|xox[bpa])[-_][A-Za-z0-9_-]{16,}|eyJ[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{10,}|-----BEGIN [A-Z ]*PRIVATE KEY-----""",
    )
    private val privateBrowserData = Regex("""\b(?:local\s*storage|session\s*storage|indexeddb|authorization\s+header|bearer\s+\S+)\b""", RegexOption.IGNORE_CASE)
    private val codeValue = Regex("""\b(?:code|number|pin)\b\s*(?:(?:is|equals)\s+|[:=]\s*)\S+""", RegexOption.IGNORE_CASE)
    private val longNumber = Regex("""\b\d{6,}\b""")
    private val mixedToken = Regex("""\b(?=[A-Za-z0-9_-]{16,}\b)(?=[A-Za-z0-9_-]*[A-Za-z])(?=[A-Za-z0-9_-]*\d)[A-Za-z0-9_-]{16,}\b""")
    private val assignment = Regex("""\b[A-Za-z][A-Za-z0-9_.-]+\s*=\s*\S+""")
    private val typedLiteral = Regex("""\b(?:type|enter|paste|input|fill(?:\s+in)?|write)\b[^.\n]*?(?:"[^"]+"|'[^']{2,}'|`[^`]+`|“[^”]+”)""", RegexOption.IGNORE_CASE)
    private val invisible = Regex("[\u200B-\u200F\u202A-\u202E\u2060-\u206F\uFEFF]")

    /** A name to offer from what the user called it: "Weekly report!" → `weekly-report`. */
    fun suggestName(title: String): String =
        title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(64).trimEnd('-')

    /** [answers] with invisible characters dropped, each part trimmed, and empty steps left out. */
    fun clean(answers: SkillAnswers): SkillAnswers = SkillAnswers(
        name = answers.name.cleaned(),
        whenToUse = answers.whenToUse.cleaned(),
        steps = answers.steps.map { it.cleaned().removePrefix("-").trim().replace(Regex("""^\d+[.)]\s*"""), "") }.filter { it.isNotEmpty() },
        doneWhen = answers.doneWhen.cleaned(),
        askWhen = answers.askWhen.cleaned(),
    )

    /** Steps typed one per line, as the form's box takes them. */
    fun stepsFromLines(text: String): List<String> = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** What keeps [answers] from being saved; empty when it can be. */
    fun problems(answers: SkillAnswers): List<SkillProblem> {
        val a = clean(answers)
        val out = mutableListOf<SkillProblem>()
        when {
            a.name.isEmpty() -> out += SkillProblem(SkillAnswerField.Name, SkillProblemKind.Missing)
            !nameRe.matches(a.name) || a.name in setOf("root", "profiles") -> out += SkillProblem(SkillAnswerField.Name, SkillProblemKind.BadName)
        }
        fun check(field: SkillAnswerField, text: String, required: Boolean, max: Int) {
            when {
                text.isEmpty() -> if (required) out += SkillProblem(field, SkillProblemKind.Missing)
                text.length > max -> out += SkillProblem(field, SkillProblemKind.TooLong)
                else -> kindOf(text)?.let { out += SkillProblem(field, it) }
            }
        }
        check(SkillAnswerField.WhenToUse, a.whenToUse, required = true, max = MAX_TEXT)
        if (a.steps.isEmpty()) out += SkillProblem(SkillAnswerField.Step(1), SkillProblemKind.Missing)
        if (a.steps.size > MAX_STEPS) out += SkillProblem(SkillAnswerField.Step(MAX_STEPS + 1), SkillProblemKind.TooLong)
        a.steps.take(MAX_STEPS).forEachIndexed { i, step -> check(SkillAnswerField.Step(i + 1), step, required = true, max = MAX_STEP) }
        check(SkillAnswerField.DoneWhen, a.doneWhen, required = false, max = MAX_TEXT)
        check(SkillAnswerField.AskWhen, a.askWhen, required = false, max = MAX_TEXT)
        return out
    }

    /** Why [text] can't go in a skill, or null when it can. */
    internal fun kindOf(text: String): SkillProblemKind? = when {
        rawSecret.containsMatchIn(text) || secretWords.containsMatchIn(text) || privateBrowserData.containsMatchIn(text) -> SkillProblemKind.Secret
        codeValue.containsMatchIn(text) || assignment.containsMatchIn(text) || typedLiteral.containsMatchIn(text) ||
            longNumber.containsMatchIn(text) || mixedToken.containsMatchIn(text) -> SkillProblemKind.RawValue
        else -> null
    }

    /**
     * The SKILL.md for [answers] (cleaned first), in Hermes's skill layout: front matter, the routine's steps, how to
     * know it's done, and where to stop and ask. Call only once [problems] is empty.
     */
    fun build(answers: SkillAnswers): String {
        val a = clean(answers)
        val title = a.name.split('-', '_').filter { it.isNotEmpty() }.joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }
        val description = "Use when " + a.whenToUse.lines().first().trim()
            .replace(Regex("^(?:use\\s+)?when\\s+", RegexOption.IGNORE_CASE), "").trimEnd('.').take(180) + "."
        val lines = buildList {
            add("---")
            add("name: ${a.name}")
            add("description: ${yamlQuoted(description)}")
            add("version: 0.1.0")
            add("author: Hermes")
            add("metadata:")
            add("  hermes:")
            add("    tags: [Workflow, Taught]")
            add("---")
            add("")
            add("# $title")
            add("")
            add("A routine the user taught Hermes. It holds only the steps; it never runs by itself or on a schedule.")
            add("")
            add("## When to Use")
            add("")
            add(a.whenToUse)
            add("")
            add("## Procedure")
            add("")
            a.steps.forEachIndexed { i, step -> add("${i + 1}. ${step.trimEnd()}") }
            add("")
            add("## Done When")
            add("")
            add(a.doneWhen.ifEmpty { "Every step above is finished and its result read back." })
            add("")
            add("## Stop and Ask")
            add("")
            if (a.askWhen.isNotEmpty()) {
                add(a.askWhen)
                add("")
            }
            add("- Ask the user for any password, code or other private value at the time it's needed. Never keep it.")
            add("- Stop when what you see differs from these steps, and say what differs.")
            add("- Ask again before paying, deleting, publishing or sending a message to anyone.")
            add("")
        }
        return lines.joinToString("\n")
    }

    /** Whether what the gateway saved is what was built: the same text, give or take a BOM and line endings. */
    fun sameContent(built: String, saved: String): Boolean = normalize(built) == normalize(saved)

    private fun normalize(text: String): String = text.removePrefix("\uFEFF").replace("\r\n", "\n").trimEnd()

    private fun String.cleaned(): String = invisible.replace(this, "").replace("\u0000", "").trim()

    private fun yamlQuoted(text: String): String = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
