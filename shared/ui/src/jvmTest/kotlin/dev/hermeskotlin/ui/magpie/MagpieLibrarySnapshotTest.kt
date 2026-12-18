package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.LibraryAgentFile
import dev.hermeskotlin.core.magpie.LibraryClaudeMem
import dev.hermeskotlin.core.magpie.LibraryDistill
import dev.hermeskotlin.core.magpie.LibraryEntry
import dev.hermeskotlin.core.magpie.LibraryItem
import dev.hermeskotlin.core.magpie.LibraryItemReply
import dev.hermeskotlin.core.magpie.LibraryKind
import dev.hermeskotlin.core.magpie.LibraryReply
import dev.hermeskotlin.core.magpie.LibrarySection
import dev.hermeskotlin.core.magpie.LibrarySemantic
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours

/** The Library tab drawn from a synthetic reply, on a phone (light and dark) and a desktop window. */
class MagpieLibrarySnapshotTest {

    private val now = Clock.System.now()
    private fun ago(hours: Int) = (now - hours.hours).toString()

    private val memories = listOf(
        LibraryItem(id = "m1", kind = "preference", status = "active", pinned = true, scope = "everywhere", tags = listOf("style", "tabs"), from = "Acme Code", used = ago(2), uses = 14),
        LibraryItem(id = "m2", kind = "fact", status = "active", scope = "agent", scopeAgent = "widget-cli", tags = listOf("build", "gradle"), updated = ago(30), uses = 3),
        LibraryItem(id = "m3", kind = "fact", status = "active", scope = "everywhere", tags = emptyList(), updated = ago(80), uses = 0),
        LibraryItem(id = "m4", kind = "procedure", status = "retired", scope = "project", tags = listOf("release"), updated = ago(400), uses = 1),
    )

    private val sections = mapOf(
        "skills" to LibrarySection(
            items = listOf(
                LibraryItem(id = "pdf-tools", name = "pdf-tools", description = "Read, fill and merge PDF files.", agents = listOf("Acme Code", "widget-cli"), size = 4200, sourceKind = "github"),
                LibraryItem(id = "charts", name = "charts", description = "Draw charts from CSV.", agents = listOf("Acme Code"), size = 1800, sourceKind = "folder"),
            ),
            found = 2, agentsCan = 3,
        ),
        "subagents" to LibrarySection(agentsCan = 1),
        "commands" to LibrarySection(items = listOf(LibraryItem(id = "review", name = "review", description = "Review the staged diff.", agents = listOf("Acme Code"), size = 600))),
        "rules" to LibrarySection(
            items = listOf(
                LibraryItem(id = "set:one", name = "Team notes", type = "instructions", on = false, empty = true, description = "Instruction set · empty · off"),
                LibraryItem(id = "rule:tests", name = "tests", type = "rule", description = "Applies to 2 path pattern(s)", size = 300),
            ),
            agentsCan = 2,
            agentFiles = listOf(LibraryAgentFile("Acme Code", "ACME.md", true), LibraryAgentFile("widget-cli", "WIDGET.md", false)),
        ),
        "hooks" to LibrarySection(),
        "projects" to LibrarySection(items = listOf(LibraryItem(id = "p1", name = "widgets", skills = 2, hooks = 1, hasInstructions = true, problems = 1))),
        "plugins" to LibrarySection(
            items = listOf(
                LibraryItem(id = "native:acme:fmt:0", name = "formatter", origin = "native", description = "Installed in Acme Code itself", version = "1.2.0", agents = listOf("Acme Code"), parts = mapOf("hook" to 3)),
                LibraryItem(id = "lib:kit", name = "starter-kit", origin = "library", description = "A starter kit", agents = listOf("widget-cli"), parts = mapOf("skills" to 2, "mcp" to 1), enabled = false, update = true),
            ),
        ),
        "artifacts" to LibrarySection(),
        "memory" to LibrarySection(
            items = memories, total = 4, kinds = mapOf("fact" to 2, "preference" to 1, "procedure" to 1), statuses = mapOf("active" to 3, "retired" to 1),
            suggestions = 2, semantic = LibrarySemantic(on = true, installed = true, read = 3, of = 4, sizeMb = 90),
            distill = LibraryDistill(on = true, last = ago(5), model = "model-a"), claudemem = LibraryClaudeMem(0),
        ),
        "shared" to LibrarySection(),
    )

    private val reply = LibraryReply(
        sections = sections,
        counts = mapOf("skills" to 2, "subagents" to 0, "commands" to 1, "rules" to 2, "hooks" to 0, "projects" to 1, "plugins" to 2, "artifacts" to 0, "memory" to 4, "shared" to 0),
        total = 12, agents = 5, dashboardUrl = "http://magpie.example:3430",
    )

    private val skill = MagpieLibraryRead(
        reply = LibraryItemReply(
            kind = "skills", id = "pdf-tools", title = "pdf-tools", format = "markdown", size = 61_800, truncated = true, file = "SKILL.md",
            files = listOf("SKILL.md", "fill.py", "README.md"),
            text = "---\nname: pdf-tools\ndescription: Read, fill and merge PDF files.\n---\n# PDF tools\n\nUse this skill when a task involves **PDF** files.\n\n" +
                "## Steps\n\n1. Read the file with `pdftotext`.\n2. Fill the form fields.\n3. Merge the pages.\n\n```\npython fill.py in.pdf out.pdf\n```\n\n> Keep the originals.",
        ),
    )

    @Test
    fun drawsThePhoneInLight() {
        val file = magpieLunaSnapshot("library-phone-light", 360, 2600, page = MagpieTab.Library) { MagpieTabScroll { MagpieLibraryView(reply, ago(0)) } }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsThePhoneInDarkOnRules() {
        val file = magpieLunaSnapshot("library-phone-dark", 360, 1800, dark = true, page = MagpieTab.Library) { MagpieTabScroll { MagpieLibraryView(reply, ago(0), openKind = LibraryKind.Rules) } }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsTheDesktopWithAnItemOpen() {
        val file = magpieLunaSnapshot("library-desktop", 1100, 1500) {
            MagpieTabScroll { MagpieLibraryView(reply, ago(0), openKind = LibraryKind.Skills, openItem = "skills|pdf-tools", read = skill) }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsTheDesktopSummaryAndAnEmptySection() {
        val file = magpieLunaSnapshot("library-desktop-summary", 1100, 1300, dark = true) {
            MagpieTabScroll { MagpieLibraryView(reply, ago(0), openKind = LibraryKind.Plugins) }
        }
        assertTrue(file.length() > 1000)
        val empty = magpieLunaSnapshot("library-phone-empty", 360, 1500) { MagpieTabScroll { MagpieLibraryView(reply, ago(0), openKind = LibraryKind.Hooks) } }
        assertTrue(empty.length() > 1000)
    }

    @Test
    fun drawsAnItemOnAPhone() {
        val file = magpieLunaSnapshot("library-item", 360, 1300) {
            MagpieLibraryItemView(LibraryEntry(LibraryKind.Skills, sections.getValue("skills").items[0]), skill, reply.dashboardUrl)
        }
        assertTrue(file.length() > 1000)
        val memory = magpieLunaSnapshot("library-item-memory", 360, 600, dark = true) {
            MagpieLibraryItemView(
                LibraryEntry(LibraryKind.Memory, memories[0]),
                MagpieLibraryRead(reply = LibraryItemReply(kind = "memory", id = "m1", title = "Preference", format = "text", size = 60, text = "Prefers tabs over spaces in every repository.", tags = listOf("style", "tabs"))),
                reply.dashboardUrl,
            )
        }
        assertTrue(memory.length() > 1000)
        val failed = magpieLunaSnapshot("library-item-error", 360, 400) {
            MagpieLibraryItemView(LibraryEntry(LibraryKind.Memory, memories[1]), MagpieLibraryRead(errors = listOf("That item is not in the library any more")), "")
        }
        assertTrue(failed.length() > 1000)
    }
}
