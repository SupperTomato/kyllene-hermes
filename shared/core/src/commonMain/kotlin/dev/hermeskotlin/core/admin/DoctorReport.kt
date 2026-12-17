package dev.hermeskotlin.core.admin

/*
 * Reading `hermes doctor`'s output into areas with a fix for each finding. The line grammar is Hermes's own
 * (hermes_cli/doctor_report.py: `◆ Title` sections, `✓`/`⚠`/`✗` checks, `→` info lines, a summary after a rule of
 * `─`); the areas and the remedy rules are adapted from gabogabucho/hermes-alado @1e1714d (MIT, Copyright (c) 2026
 * Gabriel Urrutia): app/src/lib/hermes/doctor-output.ts, app/src/features/health/areas.ts and
 * app/src/lib/hermes/remediation.ts.
 */

enum class DoctorStatus { Ok, Warn, Fail }

/** One check doctor printed: its sentence, the dim detail after it, and any `→` lines that followed. */
data class DoctorCheck(val status: DoctorStatus, val text: String, val detail: String = "", val info: List<String> = emptyList()) {
    /** Everything it said, as one line. */
    val words: String get() = (listOf(text, detail) + info).filter { it.isNotBlank() }.joinToString(" ")
}

data class DoctorSection(val title: String, val checks: List<DoctorCheck>)

/** A whole doctor run: its sections, the issues its summary listed, and whether it said all checks passed. */
data class DoctorReport(val sections: List<DoctorSection>, val issues: List<String>, val passed: Boolean, val fixed: Int) {
    val checks: List<DoctorCheck> get() = sections.flatMap { it.checks }
    val warnings: Int get() = checks.count { it.status == DoctorStatus.Warn }
    val failures: Int get() = checks.count { it.status == DoctorStatus.Fail }

    /** Whether this reads as doctor's output at all (a log cut short before any section doesn't). */
    val readable: Boolean get() = sections.isNotEmpty()
}

/** Where a finding belongs, in the order the page lists them. */
enum class DoctorArea { ModelKeys, Tools, Browser, Computer, Gateway, Security, Data }

data class DoctorAreaGroup(val area: DoctorArea, val checks: List<DoctorCheck>) {
    val worst: DoctorStatus get() = checks.maxOfOrNull { it.status } ?: DoctorStatus.Ok
}

/** What can be done about a finding from the phone. */
sealed interface DoctorRemedy {
    /** A key is missing: the Keys page, with the variable to set. */
    data class SetKey(val envVar: String?) : DoctorRemedy

    /** A `hermes …` command fixes it; the app can run it on the gateway (it asks first). [argv] has no `hermes`. */
    data class RunHermes(val argv: List<String>) : DoctorRemedy {
        val line: String get() = (listOf("hermes") + argv).joinToString(" ")
    }

    /** Only someone at the machine can fix it: the command to copy, when doctor gave one. */
    data class AtTheHost(val command: String?) : DoctorRemedy

    /** The MCP servers page. */
    data object McpServers : DoctorRemedy
}

object DoctorOutput {

    private val ANSI = Regex("\u001B\\[[0-9;]*m")
    private val NUMBERED = Regex("^\\s{2}\\d+\\. (.*)$")
    private val DETAIL = Regex("^(.*?)\\s+(\\(.*\\))$")

    /** One action-log tail of `hermes doctor` (no colours when not on a terminal, but kept safe against them). */
    fun parse(lines: List<String>): DoctorReport {
        val sections = mutableListOf<Pair<String, MutableList<DoctorCheck>>>()
        val issues = mutableListOf<String>()
        var passed = false
        var fixed = 0
        var inSummary = false
        for (raw in lines) {
            // A carriage return took the cursor back: only what came after the last one stayed on screen.
            val line = raw.replace(ANSI, "").substringAfterLast('\r').trimEnd()
            if (line.isBlank()) continue
            val bare = line.trim()
            if (bare.startsWith("┌") || bare.startsWith("│") || bare.startsWith("└")) continue
            if (bare.length >= 10 && bare.all { it == '─' || it == '═' }) {
                inSummary = true
                continue
            }
            if (bare.startsWith("◆")) {
                inSummary = false
                sections += bare.removePrefix("◆").trim() to mutableListOf()
                continue
            }
            if (inSummary) {
                NUMBERED.find(line)?.let { issues += it.groupValues[1].trim() }
                if ("All checks passed" in line) passed = true
                Regex("Fixed (\\d+) issue").find(line)?.let { fixed = it.groupValues[1].toInt() }
                continue
            }
            val status = when (bare.firstOrNull()) {
                '✓' -> DoctorStatus.Ok
                '⚠' -> DoctorStatus.Warn
                '✗' -> DoctorStatus.Fail
                else -> null
            }
            if (status != null) {
                if (sections.isEmpty()) sections += "" to mutableListOf()
                val rest = bare.drop(1).trim()
                val m = DETAIL.find(rest)
                val check = if (m != null) DoctorCheck(status, m.groupValues[1].trim(), m.groupValues[2].trim()) else DoctorCheck(status, rest)
                sections.last().second += check
                continue
            }
            if (bare.startsWith("→")) {
                val list = sections.lastOrNull()?.second ?: continue
                val last = list.lastOrNull() ?: continue
                list[list.lastIndex] = last.copy(info = last.info + bare.removePrefix("→").trim())
            }
        }
        return DoctorReport(sections.map { (t, c) -> DoctorSection(t, c.toList()) }.filter { it.checks.isNotEmpty() }, issues, passed, fixed)
    }

    /** `Session Reset (timers removed Sep 7, 2026)` reads as `Session Reset`. */
    fun sectionName(title: String): String = title.replace(Regex("\\s*\\([^)]*\\)\\s*$"), "").trim()

    private val SECTION_AREAS = mapOf(
        "Auth Providers" to DoctorArea.ModelKeys,
        "API Connectivity" to DoctorArea.ModelKeys,
        "Configuration Files" to DoctorArea.ModelKeys,
        "Retired Model" to DoctorArea.ModelKeys,
        "xAI Model Retirement" to DoctorArea.ModelKeys,
        "Python Environment" to DoctorArea.Tools,
        "Required Packages" to DoctorArea.Tools,
        "External Tools" to DoctorArea.Tools,
        "Tool Availability" to DoctorArea.Tools,
        "Skills Hub" to DoctorArea.Tools,
        "Command Installation" to DoctorArea.Tools,
        "Plugins Turned Off by an Update" to DoctorArea.Tools,
        "Plugins Listed as Both Enabled and Disabled" to DoctorArea.Tools,
        "Web Surface & Sessions" to DoctorArea.Gateway,
        "Gateway Service" to DoctorArea.Gateway,
        "s6 Supervision" to DoctorArea.Gateway,
        "Windows Gateway Autostart" to DoctorArea.Gateway,
        "Dashboard Sign-in" to DoctorArea.Security,
        "MCP Server Security" to DoctorArea.Security,
        "Security Advisories" to DoctorArea.Security,
        "SSL / CA Certificates" to DoctorArea.Security,
        "NeMo Relay Plugins" to DoctorArea.Security,
        "Directory Structure" to DoctorArea.Data,
        "Memory Provider" to DoctorArea.Data,
        "Session Reset" to DoctorArea.Data,
        "Profiles" to DoctorArea.Data,
        "Config Structure" to DoctorArea.Data,
    )

    private val BROWSER = Regex("chromium|agent-browser|lightpanda|browser|playwright", RegexOption.IGNORE_CASE)
    private val COMPUTER = Regex("\\bdisplay\\b|x11|wayland|computer use|computer_use|screen", RegexOption.IGNORE_CASE)

    fun area(check: DoctorCheck, sectionTitle: String): DoctorArea = when {
        BROWSER.containsMatchIn(check.text) -> DoctorArea.Browser
        COMPUTER.containsMatchIn(check.text) -> DoctorArea.Computer
        else -> SECTION_AREAS[sectionName(sectionTitle)] ?: DoctorArea.Tools
    }

    /** The checks by area, in [DoctorArea]'s order, problems first within each. */
    fun group(report: DoctorReport): List<DoctorAreaGroup> {
        val by = mutableMapOf<DoctorArea, MutableList<DoctorCheck>>()
        for (section in report.sections) for (check in section.checks) by.getOrPut(area(check, section.title)) { mutableListOf() } += check
        return DoctorArea.entries.mapNotNull { a -> by[a]?.let { DoctorAreaGroup(a, it.sortedByDescending { c -> c.status }) } }
    }

    private val HERMES_COMMAND = Regex("""[`'"]?\bhermes ((?:[a-z][\w-]*)(?: [\w.:/=@-]+| --?[\w-]+(?:=[\w.:/@-]+)?)*)""")
    private val ROOT_COMMAND = Regex("""[`'"]?\b((?:sudo|apt(?:-get)?|dnf|brew|pip3?|npm|npx|systemctl|loginctl|chmod|uv) [^`'"()\n]+)""")
    private val ENV_KEY = Regex("""\b([A-Z][A-Z0-9]*_(?:API_KEY|TOKEN|KEY|SECRET|ACCESS_KEY))\b""")

    /**
     * A fix for a warning or failure, when one is known; null for anything else (the row still shows). Interactive
     * Hermes commands (`setup`, `login`, `model`) aren't offered to run: they need a terminal.
     */
    fun remedy(check: DoctorCheck): DoctorRemedy? {
        if (check.status == DoctorStatus.Ok) return null
        val words = check.words
        val lower = words.lowercase()
        HERMES_COMMAND.find(words)?.let { m ->
            val argv = m.groupValues[1].trim().split(' ').filter { it.isNotBlank() }
            if (argv.isNotEmpty() && argv.first() !in INTERACTIVE) return DoctorRemedy.RunHermes(argv)
        }
        if ("libasound" in lower) return DoctorRemedy.AtTheHost("sudo apt-get install -y libasound2t64")
        ROOT_COMMAND.find(words)?.let { return DoctorRemedy.AtTheHost(it.groupValues[1].trim().trimEnd('.', ')')) }
        if ("api key" in lower || "no api key" in lower || ENV_KEY.containsMatchIn(words) || ".env" in lower && "missing" in lower) {
            return DoctorRemedy.SetKey(ENV_KEY.find(words)?.groupValues?.get(1))
        }
        if ("mcp server" in lower) return DoctorRemedy.McpServers
        if (Regex("cannot open shared object|\\.so(\\.\\d+)?\\b").containsMatchIn(lower) || COMPUTER.containsMatchIn(words)) return DoctorRemedy.AtTheHost(null)
        return null
    }

    private val INTERACTIVE = setOf("setup", "login", "model", "auth", "chat", "tui", "gateway")
}
