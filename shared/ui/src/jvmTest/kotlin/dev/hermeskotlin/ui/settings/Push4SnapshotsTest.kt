package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.inbox.InboxRun
import dev.hermeskotlin.core.push4.Push4ApprovalsStatus
import dev.hermeskotlin.core.push4.Push4ConnectorState
import dev.hermeskotlin.core.push4.Push4LogEntry
import dev.hermeskotlin.core.push4.Push4OutsideApproval
import dev.hermeskotlin.core.push4.Push4ProfilePairing
import dev.hermeskotlin.core.push4.Push4Settings
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.inbox.InboxUiState
import dev.hermeskotlin.ui.inbox.Push4InboxBotRow
import dev.hermeskotlin.ui.inbox.Push4InboxProfileErrors
import dev.hermeskotlin.ui.inbox.Push4OutsideApprovals
import dev.hermeskotlin.ui.inbox.Push4PushLogView
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class Push4SnapshotsTest {

    private val gateway = "https://hermes.fixture.example"

    @Test
    fun everythingThatSharesOrActsStartsOff() = runComposeUiTest {
        var settings by mutableStateOf(AppSettings())
        setContent {
            HermesTheme(ColorScheme.Light) {
                Push4SettingsView(settings, { settings = it(settings) }, PAGE, gateway, { _, _ -> }, {}, {}, {}, { _, _ -> }, {}, phone = true)
            }
        }
        val p = AppSettings().push4
        assertFalse(p.connectorPush || p.scriptApprovals || p.cliApprovals || p.offlineAnswers)
        assertTrue(p.blockedProfiles.isEmpty())
        onNodeWithText("Scripts on the gateway’s computer").performScrollTo().assertIsOff().performClick()
        assertTrue(settings.push4.scriptApprovals)
        onNodeWithText("@work").performScrollTo().performClick()
        assertFalse(settings.push4.allows(gateway, "work"))
        assertTrue(settings.push4.allows(gateway, "default"))
    }

    @Test
    fun snapshots() {
        for (dark in listOf(false, true)) {
            val mode = if (dark) "night" else "dawn"
            magpieSnapshot("push4-settings-$mode", heightDp = 3000, dark = dark) {
                Push4SettingsView(AppSettings(), {}, PAGE, gateway, { _, _ -> }, {}, {}, {}, { _, _ -> }, {}, phone = true)
            }
            magpieSnapshot("push4-settings-on-$mode", heightDp = 3000, dark = dark) {
                Push4SettingsView(ON, {}, PAGE_PAIRED, gateway, { _, _ -> }, {}, {}, {}, { _, _ -> }, {}, phone = true)
            }
            magpieSnapshot("push4-settings-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                Push4SettingsView(AppSettings(), {}, PAGE, gateway, { _, _ -> }, {}, {}, {}, { _, _ -> }, {}, phone = true)
            }
            magpieSnapshot("push4-inbox-bots-$mode", heightDp = 620, dark = dark) {
                Column {
                    // All bots shown, as the approvals below come from more than one.
                    Push4InboxBotRow(InboxUiState(runs = RUNS)) {}
                    Push4InboxProfileErrors(mapOf("research" to "profile store locked"), onRetry = {})
                    Push4OutsideApprovals(OUTSIDE) { _, _ -> }
                }
            }
            magpieSnapshot("push4-inbox-bots-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                Column {
                    Push4InboxBotRow(InboxUiState(runs = RUNS)) {}
                    Push4OutsideApprovals(OUTSIDE.take(1)) { _, _ -> }
                }
            }
            magpieSnapshot("push4-log-$mode", heightDp = 900, dark = dark) {
                Column { Push4PushLogView(LOG, proposals = true, onBack = {}, onClear = {}, onOpenChat = {}, onProposal = { _, _, _ -> }) }
            }
            magpieSnapshot("push4-log-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                Column { Push4PushLogView(LOG, proposals = true, onBack = {}, onClear = {}, onOpenChat = {}, onProposal = { _, _, _ -> }) }
            }
            magpieSnapshot("push4-log-empty-$mode", heightDp = 700, dark = dark) {
                Column { Push4PushLogView(emptyList(), proposals = true, onBack = {}, onClear = {}, onOpenChat = {}, onProposal = { _, _, _ -> }) }
            }
        }
    }

    private companion object {
        const val ID = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val PAGE = Push4PageState(
            profiles = listOf("default", "work"),
            connector = Push4ConnectorState(
                profiles = listOf(Push4ProfilePairing("default"), Push4ProfilePairing("work", other = true)),
            ),
            approvals = null,
            approvalsChecked = true,
            installId = ID,
            target = "https://ntfy.fixture.example/hp-0a1b2c3d",
        )
        val PAGE_PAIRED = PAGE.copy(
            connector = Push4ConnectorState(
                profiles = listOf(Push4ProfilePairing("default", ours = true), Push4ProfilePairing("work", ours = true)),
                installId = ID,
                relayUrl = "http://127.0.0.1:8789",
            ),
            approvals = Push4ApprovalsStatus(version = "0.1.0", scripts = true, cli = false, phoneScripts = true),
        )
        val ON = AppSettings(
            pushAnywhere = false,
            push4 = Push4Settings(connectorPush = true, scriptApprovals = true, cliApprovals = true, offlineAnswers = true)
                .withProfile("https://hermes.fixture.example", "work", allowed = false),
        )
        val RUNS = listOf(
            InboxRun(bot = "work", job = "digest", run = "2026-12-18_08-00-00", label = "Morning digest", at = 1_800_000_300, text = "Three things today"),
            InboxRun(bot = "default", job = "brief", run = "2026-12-18_07-00-00", label = "Brief", at = 1_800_000_200, text = "Weather and calendar"),
            InboxRun(bot = "research", job = "papers", run = "2026-12-18_06-00-00", label = "Papers", at = 1_800_000_100, text = "Two new papers"),
        )
        val OUTSIDE = listOf(
            Push4OutsideApproval("a".repeat(32), Push4OutsideApproval.SCRIPT, "UPDATE invoices SET paid = 1 WHERE id = 42", "backup.sh wants to mark an invoice paid", profile = "research", createdAt = 1_797_600_000.0),
            Push4OutsideApproval("b".repeat(32), Push4OutsideApproval.CLI, "rm -rf build/", "A terminal session wants to delete the build folder", profile = "ops", createdAt = 1_797_600_300.0),
        )
        val LOG = listOf(
            Push4LogEntry("e1", 1_800_000_300, source = "connector", kind = "approval", bot = "work", title = "Approve a command?", text = "rm -rf build/ [proposal:7]", session = "s-1"),
            Push4LogEntry("e2", 1_800_000_200, source = "anywhere", kind = "cron_run", bot = "default", title = "Morning brief", text = "Sunny, 14°. Two meetings: design review at 10, lunch with the fixture team at 12.", session = "s-2"),
            Push4LogEntry("e3", 1_800_000_100, source = "connector", kind = "reply", bot = "research", title = "Hermes", text = "The summary of both papers is ready in the chat.", session = "s-3"),
        )
    }
}
