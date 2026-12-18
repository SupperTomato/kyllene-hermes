package dev.hermeskotlin.ui.ops4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.Ops4Budget
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.cron.Ops4CatchUp
import dev.hermeskotlin.core.cron.Ops4JobsChip
import dev.hermeskotlin.core.cron.Ops4JobsChipKind
import dev.hermeskotlin.core.gateway.GatewayList
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.insights.Ops4DayReplayBuilder
import dev.hermeskotlin.core.ops4.Ops4DeviceSettings
import dev.hermeskotlin.core.ops4.Ops4HostAlertRules
import dev.hermeskotlin.core.ops4.Ops4HostAlertState
import dev.hermeskotlin.core.ops4.Ops4HostReading
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.Ops4IterationPill
import dev.hermeskotlin.ui.chat.Ops4JobsChipView
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.sessions.Ops4CronTimingForm
import dev.hermeskotlin.ui.sessions.Ops4CronTimingSection
import dev.hermeskotlin.ui.sessions.Ops4DayReplayView
import dev.hermeskotlin.ui.settings.LocalLunaSettingsLook
import dev.hermeskotlin.ui.settings.LunaGroup
import androidx.compose.runtime.CompositionLocalProvider
import dev.hermeskotlin.ui.settings.Ops4ChatSettingsRows
import dev.hermeskotlin.ui.settings.Ops4HostAlertsContent
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertTrue

/** Round 4 ops4's new views in Night and Dawn, at phone width and (the chat's pills) the cover screen's 340×350. */
class Ops4SnapshotsTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val now = System.currentTimeMillis() / 1000.0
    private val job = json.decodeFromString<CronJob>("""{"id":"j1","name":"Morning brief","schedule_display":"0 7 * * *"}""")

    private fun modes(name: String, width: Int = 360, height: Int = 800, content: @androidx.compose.runtime.Composable () -> Unit) {
        for ((mode, dark) in listOf("night" to true, "dawn" to false)) {
            val file = magpieLunaSnapshot("ops4-$name-$mode", widthDp = width, heightDp = height, dark = dark, content = content)
            assertTrue(file.length() > 0)
        }
    }

    @Test
    fun chatStatusPills() {
        val pills = @androidx.compose.runtime.Composable {
            Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Ops4IterationPill(23L, Ops4Budget(60)) {}
                Ops4IterationPill(52L, Ops4Budget(60)) {}
                Ops4IterationPill(7L, Ops4Budget(null)) {}
                Ops4JobsChipView(Ops4JobsChip(Ops4JobsChipKind.Scheduled, listOf(job), now + 5 * 3600)) {}
                Ops4JobsChipView(Ops4JobsChip(Ops4JobsChipKind.Running, listOf(job, job.copy(id = "j2")), null)) {}
                Ops4JobsChipView(Ops4JobsChip(Ops4JobsChipKind.Failed, listOf(job), null)) {}
            }
        }
        modes("chat-pills", height = 420, content = pills)
        modes("chat-pills-cover", width = 340, height = 350, content = pills)
    }

    @Test
    fun jobTimingSection() {
        modes("job-timing", height = 700) {
            val form = Ops4CronTimingForm().apply {
                expanded = true
                timezone.setTextAndPlaceCursorAtEnd("Europe/Berlin")
                grace.setTextAndPlaceCursorAtEnd("30")
                catchUp = Ops4CatchUp.RunOnce
            }
            Column(Modifier.padding(12.dp).fillMaxWidth().glass(RoundedCornerShape(Theme[radii][radiusLarge])).padding(12.dp)) {
                Ops4CronTimingSection(form, enabled = true)
            }
        }
    }

    @Test
    fun settingsRows() {
        val gw = "https://gateway.fixture.example"
        val device = Ops4DeviceSettings(hostAlerts = true, hostAlertGateways = listOf(gw))
        val settings = AppSettings(ops4Device = device)
        val alerts = Ops4HostAlertRules.evaluate(device, gw, Ops4HostReading(40.0, 95.0, 93.0, true), Ops4HostAlertState(), 0).first
        val gateways = GatewayList(listOf(SavedGateway(gw, name = "Home PC"), SavedGateway("https://laptop.fixture.example", name = "Laptop")), currentUrl = gw)
        // Settings draws its rows in the Luna look (no icon on a switch row); tall enough for every row.
        modes("settings", height = 2300) {
            CompositionLocalProvider(LocalLunaSettingsLook provides true) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LunaGroup("Replies") { Ops4ChatSettingsRows(settings) {} }
                LunaGroup("Delivery") { Ops4HostAlertsContent(settings, {}, gateways, alerts, null) }
            }
            }
        }
    }

    @Test
    fun dayReplay() {
        val h = 3_600.0
        val sessions = listOf(
            SessionSummary(id = "a", title = "Plan the trip", source = "desktop", startedAt = now - 3 * h, lastActive = now - 1 * h),
            SessionSummary(id = "b", title = "Fix the printer", source = "telegram", startedAt = now - 9 * h, lastActive = now - 8.5 * h),
            SessionSummary(id = "c", title = "Notes", source = "desktop", startedAt = now - 20 * h, lastActive = now - 19 * h),
            SessionSummary(id = "r", title = "Morning brief", source = "cron", startedAt = now - 2 * h, lastActive = now - 2 * h + 40),
        )
        val replay = Ops4DayReplayBuilder.build(now, sessions, emptyList(), null, mapOf("done" to 12, "running" to 1))
        modes("day-replay", height = 900) { Ops4DayReplayView(replay, onRefresh = {}, startHour = 21) }
    }
}
