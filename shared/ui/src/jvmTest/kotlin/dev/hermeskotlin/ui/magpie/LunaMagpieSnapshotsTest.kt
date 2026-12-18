package dev.hermeskotlin.ui.magpie

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The Magpie page in Luna's look at the design's phone size (360×880) in Night and Dawn: the page itself while a tab is
 * read, when a read failed, and when the gateway hasn't the plugin, plus the shared stat tiles. Each tab's own views,
 * from invented replies, are drawn by its `Magpie<Tab>SnapshotTest` (names ending -phone-dark and -phone-light).
 */
class LunaMagpieSnapshotsTest {

    private val modes = listOf("night" to true, "dawn" to false)

    @Test
    fun thePageWhileATabIsRead() {
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("luna-magpie-loading-$mode", heightDp = 880, dark = dark, page = MagpieTab.Overview) {
                MagpieLoaded(MagpieLoad<Unit>(loading = true)) {}
            }
            assertTrue(file.length() > 1000)
        }
    }

    @Test
    fun thePageWhenAReadFailed() {
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("luna-magpie-error-$mode", heightDp = 880, dark = dark, page = MagpieTab.Quotas) {
                MagpieLoaded(MagpieLoad<Unit>(error = "magpie-stats: the gateway timed out after 20 s")) {}
            }
            assertTrue(file.length() > 1000)
        }
    }

    @Test
    fun thePageWithoutThePlugin() {
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("luna-magpie-not-installed-$mode", heightDp = 880, dark = dark) {
                MagpieView(MagpieUiState(installed = false), onBack = {}, onSelect = {}, onSelectGroup = {}, onRefresh = {}, place = "Home gateway")
            }
            assertTrue(file.length() > 1000)
        }
    }

    @Test
    fun theSharedStatTilesAndRows() {
        val trend = listOf(12.0, 18.0, 15.0, 22.0, 30.0, 26.0, 34.0, 41.0, 38.0, 47.0)
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("luna-magpie-kit-$mode", heightDp = 880, dark = dark, page = MagpieTab.Overview) {
                MagpieTabScroll {
                    MagpieSectionTitle("This week")
                    MagpieStatGrid(
                        listOf(
                            MagpieStat("4,812", "Requests", "312 today", trend = trend),
                            MagpieStat("$18.40", "Cost", "0.4¢ a request", trend = trend.reversed(), trendColor = magpieSeriesColor(2)),
                            MagpieStat("97.2%", "Cache hits", "1.9M tokens read", MagpieTone.Good, trend = trend.map { 90 + it / 10 }),
                            MagpieStat("0.8%", "Errors", "38 failed, 12 retried", MagpieTone.Bad, trend = trend.map { it % 7 }),
                        ),
                    )
                    MagpieCard(title = "Models", subtitle = "By requests, last 7 days", icon = MagpieTab.Models.icon, tint = magpieSeriesColor(1)) {
                        listOf("Model A" to 0.62, "Model B" to 0.27, "Model C" to 0.11).forEachIndexed { i, (name, share) ->
                            MagpieRow(name, detail = magpiePercent(share), value = magpieCount((share * 4812).toLong()))
                            MagpieMeter(share, tone = MagpieTone.Accent)
                            if (i < 2) MagpieDivider()
                        }
                    }
                    MagpieCard(title = "Requests a day") {
                        MagpieStackedBars(
                            trend.map { listOf(it * 0.6, it * 0.3, it * 0.1) },
                            listOf(magpieSeriesColor(0), magpieSeriesColor(1), magpieSeriesColor(2)),
                            height = 110.dp,
                        )
                        MagpieShareBar(listOf(6.0, 3.0, 1.0), listOf(magpieSeriesColor(0), magpieSeriesColor(1), magpieSeriesColor(2)))
                    }
                    MagpieNotice("Two accounts are close to their weekly limit.")
                }
            }
            assertTrue(file.length() > 1000)
        }
    }
}
