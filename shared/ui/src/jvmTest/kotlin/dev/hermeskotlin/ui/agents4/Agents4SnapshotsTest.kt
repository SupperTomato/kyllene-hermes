package dev.hermeskotlin.ui.agents4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.agents4.BotPausePlan
import dev.hermeskotlin.core.agents4.BotPauseRecord
import dev.hermeskotlin.core.agents4.BotPauseReport
import dev.hermeskotlin.core.agents4.BotPausedRoutine
import dev.hermeskotlin.core.agents4.BotRunningTurn
import dev.hermeskotlin.core.agents4.ForgetTopicResult
import dev.hermeskotlin.core.agents4.LearnedSkill
import dev.hermeskotlin.core.agents4.LearnedSkillChange
import dev.hermeskotlin.core.agents4.LearnedSkills
import dev.hermeskotlin.core.agents4.RememberedEntry
import dev.hermeskotlin.core.agents4.SessionChanges
import dev.hermeskotlin.core.agents4.SessionVerification
import dev.hermeskotlin.core.chat.CheckpointDiff
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/** Pictures of agents4's new pages, sheets and dialogs, in Night and Dawn, at phone width and on the cover screen. */
class Agents4SnapshotsTest {

    private fun both(name: String, height: Int = 900, cover: Boolean = true, content: @Composable () -> Unit) {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            assertTrue(magpieSnapshot("ag4-$name-$mode", 412, height, dark) { content() }.exists())
            if (cover) assertTrue(magpieSnapshot("ag4-$name-$mode-cover", 340, 350, dark) { content() }.exists())
        }
    }

    @Composable
    private fun Centered(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) { content() }
    }

    private val plan = BotPausePlan(
        turns = listOf(BotRunningTurn(listOf("s1"), "Tidy the invoices folder")),
        routines = listOf(BotPausedRoutine("j1", "ops", "Check the backups"), BotPausedRoutine("j2", "ops", "Weekly report")),
    )

    @Test
    fun pauseDialogs() {
        both("pause-ask", 640) { Centered { BotPauseDialogPreview("Ops", plan, null, null, resume = false) } }
        both("pause-done", 520) { Centered { BotPauseDialogPreview("Ops", null, null, BotPauseReport(turnsStopped = 1, routinesPaused = 2), resume = false) } }
        val record = BotPauseRecord("https://gw.fixture.example", "ops", routines = plan.routines)
        both("resume-ask", 560) { Centered { BotPauseDialogPreview("Ops", null, record, null, resume = true) } }
    }

    private val entries = listOf(
        RememberedEntry("memory:memory:0:a", null, "Hermes", "memory", "Dentist", "Dentist appointment moved to Friday at 9."),
        RememberedEntry("memory:profile:2:b", "ops", "Ops", "profile", "Dentist", "Prefers the dentist near the station."),
        RememberedEntry("memory:memory:5:c", "scribe", "Scribe", "memory", "Notes", "Remind about the dentist bill next month."),
    )

    @Test
    fun forgetTopicPage() {
        val ui = ForgetTopicUi(result = ForgetTopicResult(entries), picked = setOf(entries[0].key, entries[2].key))
        both("forget", 1100) {
            ForgetTopicView(TextFieldState("dentist"), everyBot = true, onEveryBot = {}, ui = ui, onSearch = {}, onToggle = {}, onAll = {}, onForget = {}, onBack = {})
        }
        both("forget-confirm", 620) { Centered { ForgetTopicConfirm(listOf(entries[0], entries[2]), onDismiss = {}, onConfirm = {}, inPlace = true) } }
    }

    private val diff = "--- a/app.py\n+++ b/app.py\n@@ -1,4 +1,5 @@\n import os\n-def main():\n+def main(argv=None):\n+    \"\"\"Entry point.\"\"\"\n     run()\n"

    @Test
    fun sessionChangesCard() {
        val changes = SessionChanges(diff = CheckpointDiff(stat = " app.py | 3 ++-\n 1 file changed, 2 insertions(+), 1 deletion(-)", diff = diff), diffLines = 8)
        val verified = SessionVerification("passed", command = "pytest -q tests/test_app.py", summary = "12 passed in 0.8s")
        both("session-changes", 560) {
            Box(Modifier.padding(16.dp)) { SessionChangesCardView(expanded = true, changes = changes, verification = verified, onToggle = {}) }
        }
        both("session-changes-unverified", 420, cover = false) {
            Box(Modifier.padding(16.dp)) { SessionChangesCardView(expanded = true, changes = changes, verification = SessionVerification("unverified"), onToggle = {}) }
        }
    }

    @Test
    fun learnedPage() {
        val learned = LearnedSkills(
            created = listOf(LearnedSkill("csv-tidy", createdBy = "agent", createdAt = "2026-12-17T09:00:00+00:00", useCount = 2, new = true)),
            improved = listOf(LearnedSkill("git-release-notes", patchCount = 3, lastPatchedAt = "2026-12-16T09:00:00+00:00", useCount = 9)),
            changes = listOf(LearnedSkillChange("e1", "2026-12-16T09:00:00+00:00", "agent", "patch", "git-release-notes", "--- a/SKILL.md\n+++ b/SKILL.md\n@@ -3,2 +3,3 @@\n ## Steps\n-1. Read the log\n+1. Read the log since the last tag\n+2. Group by scope\n")),
            fromPlugin = true,
        )
        both("learned", 1100) { LearnedThisWeekView(LearnedLoad.Ready(learned), null, onBack = {}, onRefresh = {}, open = "git-release-notes") }
        val fallback = LearnedSkills(emptyList(), listOf(LearnedSkill("csv-tidy", createdBy = "agent", useCount = 2)), emptyList(), fromPlugin = false)
        both("learned-noplugin", 700, cover = false) { LearnedThisWeekView(LearnedLoad.Ready(fallback), null, onBack = {}, onRefresh = {}) }
    }

    @Test
    fun lunaSkillOffer() {
        both("skill-offer", 420) { Box(Modifier.padding(16.dp)) { LunaSkillOfferCardView(LunaSkillOfferStep.Asking, onAdd = {}, onNotNow = {}, onClose = {}) } }
        both("skill-added", 300, cover = false) { Box(Modifier.padding(16.dp)) { LunaSkillOfferCardView(LunaSkillOfferStep.Added, onAdd = {}, onNotNow = {}, onClose = {}) } }
    }
}
