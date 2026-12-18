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

    // ---- Nous Portal ----

    private val billing = dev.hermeskotlin.core.portal4.BillingState(
        ok = true, loggedIn = true, orgName = "Fixture Team", role = "ADMIN", isAdmin = true, canCharge = true,
        balanceDisplay = "$12.50", chargePresets = listOf("10", "25", "50"), chargePresetsDisplay = listOf("$10", "$25", "$50"),
        card = dev.hermeskotlin.core.portal4.BillingCard("visa", "4242", "Visa •••• 4242"),
        autoReload = dev.hermeskotlin.core.portal4.BillingAutoReload(true, "5", "$5", "20", "$20"),
    )
    private val subscription = dev.hermeskotlin.core.portal4.SubscriptionState(
        ok = true, loggedIn = true,
        current = dev.hermeskotlin.core.portal4.SubscriptionCurrent(tierName = "Plus", monthlyCredits = "20", creditsRemaining = "$8.10"),
    )

    @Composable
    private fun Portal(account: GatewayAccountLoad, cloud: CloudLoad) {
        PortalView(
            account, cloud, gatewaySignIn = null, busy = false, chargeNote = null, onBack = {}, onRefresh = {}, onGatewaySignIn = {}, onOpen = {},
            onTopUp = {}, onAutoRefill = {}, onConnectors = {}, onSwitchAccount = {}, onDelete = { _, _ -> }, onCloudSignIn = {}, onCloudSignOut = {},
            onPickOrg = {}, onConnectAgent = {},
        )
    }

    @Test
    fun portalPage() {
        val agents = dev.hermeskotlin.core.portal4.CloudAgents.Listed(
            listOf(
                dev.hermeskotlin.core.portal4.CloudAgent("a1", "Research helper", "running", "https://a1.fixture.example", "active"),
                dev.hermeskotlin.core.portal4.CloudAgent("a2", "New agent", "provisioning", null, "unknown"),
            ),
            null,
        )
        both("portal", 1400) { Portal(GatewayAccountLoad.Ready(billing, subscription), CloudLoad.Ready(agents)) }
        val code = dev.hermeskotlin.core.portal4.PortalDeviceCode("dc", "WXYZ-1234", "https://portal.fixture.example/device", "https://portal.fixture.example/device", 600, 5)
        both("portal-signedout", 900, cover = false) {
            Portal(GatewayAccountLoad.Ready(dev.hermeskotlin.core.portal4.BillingState(ok = true, loggedIn = false), null), CloudLoad.Waiting(code))
        }
    }

    @Composable
    private fun Ask(ask: PortalAsk) {
        Centered {
            PortalDialogs(ask, {}, { _, _, _ -> }, {}, { _, _, _ -> }, { _, _, _ -> }, {}, {}, {}, {}, inPlace = true)
        }
    }

    @Test
    fun portalDialogs() {
        both("portal-topup-confirm", 520) { Ask(PortalAsk.ConfirmTopUp("25", "$25", "Visa •••• 4242")) }
        both("portal-autorefill-confirm", 520, cover = false) { Ask(PortalAsk.ConfirmAutoRefill(true, "5", "20", "Visa •••• 4242")) }
        both("portal-delete", 640) { Ask(PortalAsk.DeleteFirst("$12.50", "Plus")) }
        both("portal-delete-second", 520, cover = false) { Ask(PortalAsk.DeleteSecond("https://portal.fixture.example")) }
    }

    @Test
    fun portalConnectors() {
        val data = ConnectorsData(
            catalog = listOf(
                dev.hermeskotlin.core.portal4.ConnectorCatalogRow("gmail", "Gmail", "Read and send mail", "mail"),
                dev.hermeskotlin.core.portal4.ConnectorCatalogRow("notion", "Notion", "Pages and databases", "docs"),
            ),
            accounts = listOf(dev.hermeskotlin.core.portal4.ConnectorAccount("c1", "gmail", "ACTIVE", null, "Work mail", "work", true)),
            rows = listOf(dev.hermeskotlin.core.portal4.ConnectorRow("gmail", true, true)),
            policy = dev.hermeskotlin.core.portal4.ConnectorPolicy("R1", "deny", mapOf("gmail" to listOf("send"))),
        )
        val tools = listOf(
            dev.hermeskotlin.core.portal4.ConnectorTool("read", "Read mail", "Search and read messages"),
            dev.hermeskotlin.core.portal4.ConnectorTool("send", "Send mail", "Send a message as you"),
        )
        both("portal-connectors", 1000) {
            PortalConnectorsView(ConnectorsLoad.Ready(data), null, "gmail", tools, {}, {}, {}, {}, {}, {}, { _, _, _ -> })
        }
    }
}
