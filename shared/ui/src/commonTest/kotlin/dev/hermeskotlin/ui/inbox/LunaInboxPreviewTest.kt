package dev.hermeskotlin.ui.inbox

import kotlin.test.Test
import kotlin.test.assertEquals

/** A report's start on its Inbox row: a Markdown table reads as its cells, not as pipes and rules. */
class LunaInboxPreviewTest {
    @Test
    fun aTableReadsAsItsCells() {
        val report = "**Backups:** all 6 finished.\n\n| Host | Size |\n|---|---|\n| nas | 412 GB |\n"
        assertEquals("Backups: all 6 finished. Host · Size nas · 412 GB", report.toPreview())
    }

    @Test
    fun aRowLeavesOutTheHeadingItOpensWith() {
        assertEquals("Weather: clear", "# Morning briefing\n\n**Weather:** clear".lunaRowPreview())
        assertEquals("Only a heading", "# Only a heading".lunaRowPreview())
    }

    @Test
    fun textWithoutATableIsAsBefore() {
        assertEquals("Outside -12 Inside 20", "- Outside -12\n* Inside 20".toPreview())
    }

    @Test
    fun aJobsIconFollowsWhatItsNameSays() {
        assertEquals(lunaJobIcon("Morning briefing"), lunaJobIcon("Daily brief"))
        assertEquals(lunaJobIcon("nightly-backup"), lunaJobIcon("NAS backup"))
        assertEquals(lunaJobIcon("Something else"), lunaJobIcon("Water the plants"))
    }
}
