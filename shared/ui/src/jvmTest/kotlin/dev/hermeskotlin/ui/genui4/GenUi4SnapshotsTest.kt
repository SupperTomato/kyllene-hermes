package dev.hermeskotlin.ui.genui4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.plugins.GenUiBoardLink
import dev.hermeskotlin.core.plugins.GenUiDashboard
import dev.hermeskotlin.core.plugins.GenUiDashboardLink
import dev.hermeskotlin.core.plugins.GenUiDashboardStatus
import dev.hermeskotlin.core.plugins.GenUiPage
import dev.hermeskotlin.core.plugins.GenUiRevision
import dev.hermeskotlin.ui.chat.GenUiBoardDetailsView
import dev.hermeskotlin.ui.chat.GenUiBoardFrame
import dev.hermeskotlin.ui.chat.GenUiPageBody
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.plugins.GenUiDashboardIndex
import dev.hermeskotlin.ui.plugins.GenUiDashboardStatusView
import dev.hermeskotlin.ui.plugins.GenUiWebappLink
import dev.hermeskotlin.ui.plugins.GenUiWebappRow
import kotlin.test.Test
import kotlin.test.assertTrue

/** Round 4 genui4's new views in Night and Dawn, at phone width and on the cover screen's 340×350. */
class GenUi4SnapshotsTest {

    private fun modes(name: String, width: Int = 360, height: Int = 800, content: @Composable () -> Unit) {
        for ((mode, dark) in listOf("night" to true, "dawn" to false)) {
            val file = magpieLunaSnapshot("genui4-$name-$mode", widthDp = width, heightDp = height, dark = dark, content = content)
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    private val inChat: @Composable (@Composable () -> Unit) -> Unit = { card ->
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { card() }
    }

    private val boardStates: @Composable () -> Unit = {
        inChat {
            GenUiBoardFrame {
                GenUiPageBody(GenUiPage.Text("**Kyoto in three days**\n\n| Day | Plan |\n|---|---|\n| 1 | Fushimi Inari, Gion |\n| 2 | Arashiyama |\n| 3 | Nishiki Market |"), null, null, onRetry = {})
            }
            GenUiBoardFrame { GenUiPageBody(GenUiPage.PluginMissing, null, null, onRetry = {}) }
            GenUiBoardFrame { GenUiPageBody(GenUiPage.Missing, null, null, onRetry = {}) }
            GenUiBoardFrame { GenUiPageBody(null, null, null, onRetry = {}) }
            GenUiBoardFrame {
                GenUiBoardDetailsView(
                    versions = ApiResult.Success(listOf(GenUiRevision(3, true), GenUiRevision(2), GenUiRevision(1))),
                    links = ApiResult.Success(listOf(GenUiBoardLink("0badc0de", "Last quarter"), GenUiBoardLink("1234abcd", "Regional split"))),
                    copying = false, onCopy = {}, onOpen = {}, onRetry = {},
                )
            }
        }
    }

    @Test
    fun boardCardsInAReply() {
        modes("board", height = 1400, content = boardStates)
        modes("board-cover", width = 340, height = 350, content = boardStates)
    }

    private val dashboards = listOf(
        GenUiDashboard("today", "Today", "today"),
        GenUiDashboard("sales", "Weekly sales and returns by region", "dashboard"),
        GenUiDashboard("fixture", "Fixture dashboard", "dashboard"),
    )

    @Test
    fun dashboardsList() {
        modes("dashboards") { GenUiDashboardIndex(dashboards, loading = false, failed = false, onBack = {}, onRetry = {}, open = {}) }
        modes("dashboards-partial") { GenUiDashboardIndex(dashboards.take(1), loading = false, failed = true, onBack = {}, onRetry = {}, open = {}) }
        modes("dashboards-empty") { GenUiDashboardIndex(emptyList(), loading = false, failed = false, onBack = {}, onRetry = {}, open = {}) }
        modes("dashboards-cover", width = 340, height = 350) { GenUiDashboardIndex(dashboards, loading = false, failed = false, onBack = {}, onRetry = {}, open = {}) }
    }

    @Test
    fun dashboardStatus() {
        val ready = GenUiWebappLink.Ready(GenUiDashboardLink("https://fixture.example/?profile=work#/genui-board/sales", inApp = true))
        modes("status") {
            GenUiDashboardStatusView(
                "Weekly sales and returns by region", GenUiDashboardStatus("2026-12-18T09:00:00Z", refreshing = true),
                checking = false, readFailed = false, refreshFailed = false, requesting = false,
                onBack = {}, onCheck = {}, onRefresh = {},
            ) { GenUiWebappRow(ready) {} }
        }
        modes("status-off") {
            GenUiDashboardStatusView(
                "Today", GenUiDashboardStatus(null, refreshing = false, error = "The fixture source timed out."),
                checking = false, readFailed = false, refreshFailed = true, requesting = false,
                onBack = {}, onCheck = {}, onRefresh = {},
            ) { GenUiWebappRow(GenUiWebappLink.Off) {} }
        }
        modes("status-cover", width = 340, height = 350) {
            GenUiDashboardStatusView(
                "Weekly sales", GenUiDashboardStatus("2026-12-18T09:00:00Z", refreshing = false),
                checking = false, readFailed = false, refreshFailed = false, requesting = false,
                onBack = {}, onCheck = {}, onRefresh = {},
            ) { GenUiWebappRow(ready) {} }
        }
    }
}
