package dev.hermeskotlin.core.admin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `hermes doctor`'s output read into sections, areas and a fix for each finding. */
class DoctorReportTest {
    private val doctorLog = listOf(
        "",
        "┌─────────────────────────────────────────────────────────┐",
        "│                 🩺 Hermes Doctor                        │",
        "└─────────────────────────────────────────────────────────┘",
        "",
        "◆ Security Advisories",
        "  ✓ No known advisories",
        "",
        "◆ Configuration Files",
        "  ⚠ No API key found in ~/.hermes/.env, config.yaml or the credential pool",
        "    → Set OPENROUTER_API_KEY or run hermes setup",
        "  ✓ config.yaml found (v21)",
        "",
        "◆ External Tools",
        "  ✓ git (2.45)",
        "  ✗ agent-browser Chromium exits 127 (libasound.so.2: cannot open shared object file)",
        "  ⚠ Stale root-level config keys: provider (should be under 'model:' section)",
        "    → run 'hermes config migrate' to move them",
        "\r  Running 4 connectivity checks in parallel…\r",
        "◆ API Connectivity",
        "  ✓ OpenRouter (200)",
        "◆ Session Reset (timers removed Sep 7, 2026)",
        "  ⚠ MCP server 'files' has suspicious stdio command",
        "",
        "────────────────────────────────────────────────────────────",
        "  Found 3 issue(s) to address:",
        "",
        "  1. Set an API key",
        "  2. Install libasound2",
        "  3. Run hermes config migrate",
        "",
        "  Tip: run 'hermes doctor --fix' to auto-fix what's possible.",
    )

    @Test
    fun doctorOutputIsReadIntoSectionsChecksAndIssues() {
        val report = DoctorOutput.parse(doctorLog)

        assertTrue(report.readable)
        assertEquals(listOf("Security Advisories", "Configuration Files", "External Tools", "API Connectivity", "Session Reset (timers removed Sep 7, 2026)"), report.sections.map { it.title })
        assertEquals(1, report.failures)
        assertEquals(3, report.warnings)
        assertEquals(3, report.issues.size)
        assertFalse(report.passed)
        val key = report.sections[1].checks.first()
        assertEquals(DoctorStatus.Warn, key.status)
        assertEquals(listOf("Set OPENROUTER_API_KEY or run hermes setup"), key.info)
        val git = report.sections[2].checks.first()
        assertEquals("git", git.text)
        assertEquals("(2.45)", git.detail)
        assertEquals("Session Reset", DoctorOutput.sectionName(report.sections[4].title))
    }

    @Test
    fun aCleanRunPassesAndTextThatIsntDoctorsIsNotReadable() {
        val ok = DoctorOutput.parse(listOf("◆ Python Environment", "  ✓ Python 3.12", "─".repeat(60), "  All checks passed! 🎉"))
        assertTrue(ok.passed)
        assertEquals(0, ok.warnings + ok.failures)
        assertFalse(DoctorOutput.parse(listOf("Traceback (most recent call last):", "boom")).readable)
    }

    @Test
    fun doctorFindingsGoToTheirAreasWorstFirst() {
        val groups = DoctorOutput.group(DoctorOutput.parse(doctorLog))
        val areas = groups.map { it.area }

        assertEquals(listOf(DoctorArea.ModelKeys, DoctorArea.Tools, DoctorArea.Browser, DoctorArea.Security, DoctorArea.Data), areas)
        // The browser check is pulled out of External Tools by what it says.
        assertEquals(DoctorStatus.Fail, groups.first { it.area == DoctorArea.Browser }.worst)
        val tools = groups.first { it.area == DoctorArea.Tools }.checks
        assertEquals(DoctorStatus.Warn, tools.first().status)
    }

    @Test
    fun eachKindOfFindingGetsItsFix() {
        val report = DoctorOutput.parse(doctorLog)
        val checks = report.checks

        // A hermes command that runs without a terminal is offered to run; `setup` (interactive) is not.
        val migrate = assertIs<DoctorRemedy.RunHermes>(DoctorOutput.remedy(checks.first { "Stale root-level" in it.text }))
        assertEquals(listOf("config", "migrate"), migrate.argv)
        assertEquals("hermes config migrate", migrate.line)
        val key = assertIs<DoctorRemedy.SetKey>(DoctorOutput.remedy(checks.first { "No API key" in it.text }))
        assertEquals("OPENROUTER_API_KEY", key.envVar)
        val lib = assertIs<DoctorRemedy.AtTheHost>(DoctorOutput.remedy(checks.first { "libasound" in it.words }))
        assertEquals("sudo apt-get install -y libasound2t64", lib.command)
        assertEquals(DoctorRemedy.McpServers, DoctorOutput.remedy(checks.first { "MCP server" in it.text }))
        assertNull(DoctorOutput.remedy(checks.first { it.text == "git" }))
    }
}
