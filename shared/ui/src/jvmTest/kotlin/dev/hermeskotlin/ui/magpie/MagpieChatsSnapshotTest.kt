package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.magpie.ChatsChat
import dev.hermeskotlin.core.magpie.ChatsMatch
import dev.hermeskotlin.core.magpie.ChatsModel
import dev.hermeskotlin.core.magpie.ChatsReply
import dev.hermeskotlin.core.magpie.ChatsTokens
import dev.hermeskotlin.core.magpie.ChatsTotals
import dev.hermeskotlin.core.magpie.ChatsUnmatched
import dev.hermeskotlin.core.sessions.SessionTotals
import dev.hermeskotlin.designsystem.LocalDesktopLayout
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.ui.chat.UsageSheetState
import dev.hermeskotlin.ui.chat.UsageSheetView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.designsystem.HermesTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime

/** Synthetic Chats replies, shaped like the plugin's: no real chat, model or account in them. */
@OptIn(ExperimentalTime::class)
internal object ChatsSamples {
    private val now = Clock.System.now()
    private fun ago(minutes: Int) = (now - minutes.minutes).toString()
    private val dayStart = (now - 24.hours).toString()

    /** Slot of the last 24 hours [minutesAgo] minutes back. */
    private fun slot(minutesAgo: Int) = ((24 * 60 - minutesAgo) / 15).toDouble()

    val tripPlan = ChatsChat(
        id = "chat-1", title = "Plan the spring trip to the coast", source = "local", openable = true,
        startedAt = ago(600), lastAt = ago(12), subagents = 2, matched = true, cost = 1.84, costSource = "magpie",
        requests = 64, errors = 2, tokens = ChatsTokens(fresh = 182_000, cached = 1_240_000, cacheWrite = 64_000, output = 38_000),
        models = listOf(ChatsModel("Model Alpha", 48, 1.52), ChatsModel("model-beta", 12, 0.28), ChatsModel("model-gamma", 4, 0.04)),
        activity = listOf(listOf(slot(590), 6.0, 0.2, 0.0), listOf(slot(420), 10.0, 0.3, 1.0), listOf(slot(300), 20.0, 0.6, 0.0), listOf(slot(60), 18.0, 0.5, 1.0), listOf(slot(15), 10.0, 0.24, 0.0)),
    )

    private val chats = listOf(
        tripPlan,
        ChatsChat(
            id = "chat-2", title = "Refactor the parser", source = "cli", openable = true, startedAt = ago(1300), lastAt = ago(200),
            matched = true, cost = 0.62, costSource = "magpie", requests = 31, errors = 0,
            tokens = ChatsTokens(fresh = 90_000, cached = 410_000, cacheWrite = 12_000, output = 21_000),
            models = listOf(ChatsModel("model-beta", 31, 0.62)),
            activity = listOf(listOf(slot(1200), 9.0, 0.2, 0.0), listOf(slot(260), 22.0, 0.42, 0.0)),
        ),
        ChatsChat(
            id = "chat-3", title = "", source = "oneshot", startedAt = ago(400), lastAt = ago(395), matched = false, estimate = true,
            cost = 0.03, costSource = "price", requests = 2, tokens = ChatsTokens(fresh = 4_000, output = 900),
            models = listOf(ChatsModel("model-delta", 0, null)),
        ),
        ChatsChat(
            id = "chat-4", title = "Weekly report draft with a rather long title that needs to wrap onto two lines", source = "telegram",
            openable = true, startedAt = ago(3000), lastAt = ago(2900), matched = true, cost = 0.21, costSource = "magpie", requests = 9,
            errors = 0, tokens = ChatsTokens(fresh = 30_000, cached = 60_000, output = 5_000), models = listOf(ChatsModel("Model Alpha", 9, 0.21)),
        ),
        ChatsChat(
            id = "chat-5", title = "Scheduled inbox check", source = "cron", startedAt = ago(5000), lastAt = ago(4990), matched = false, estimate = true,
            cost = null, costSource = "none", requests = 1, tokens = ChatsTokens(fresh = 1_200, output = 100),
        ),
    )

    val reply = ChatsReply(
        days = 7,
        chats = chats,
        totals = ChatsTotals(chats = 5, matched = 3, estimated = 2, requests = 104, tokens = 2_157_000, cost = 2.67, estimatedCost = 0.03, errors = 2),
        filter = "Hermes’s own key: every request is Hermes’s",
        unmatched = ChatsUnmatched(requests = 7, cost = 0.05, noSession = 5, otherSession = 2),
        dayStart = dayStart,
    )

    val estimate = chats[2]
}

class MagpieChatsSnapshotTest {

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theUsageSheetShowsWhatTheChatCostThroughMagpieOnlyWhenFound() {
        val totals = SessionTotals(inputTokens = 1_000, outputTokens = 200, apiCalls = 3, estimatedCostUsd = 0.1, model = "model-alpha")
        for (found in listOf(true, false)) {
            runSkikoComposeUiTest(size = Size(448f, 1400f), density = Density(1f)) {
                setContent {
                    CompositionLocalProvider(LocalDesktopLayout provides false) {
                        HermesTheme(ColorScheme.Light) {
                            Box(Modifier.size(448.dp, 1400.dp)) {
                                UsageSheetView(
                                    visible = true,
                                    state = UsageSheetState(totals = totals, magpie = ChatsMatch(ChatsSamples.tripPlan, exact = true).takeIf { found }),
                                    live = null,
                                    onDismiss = {},
                                )
                            }
                        }
                    }
                }
                waitUntil { onAllNodes(hasText("Input"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                val section = onAllNodes(hasText("Through Magpie"), useUnmergedTree = true).fetchSemanticsNodes()
                assertEquals(found, section.isNotEmpty(), "the section shows only for a chat Magpie lists")
                if (found) {
                    assertTrue(onAllNodes(hasText("Billed by Magpie"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
                    assertTrue(onAllNodes(hasText("model-beta"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
                }
            }
        }
    }

    @Test
    fun drawsTheTabOnAPhoneLight() {
        val file = magpieLunaSnapshot("chats-phone-light", heightDp = 2300, page = MagpieTab.Chats) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { MagpieChatsView(ChatsSamples.reply) }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsTheTabOnAPhoneDark() {
        val file = magpieLunaSnapshot("chats-phone-dark", heightDp = 2300, dark = true, page = MagpieTab.Chats) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { MagpieChatsView(ChatsSamples.reply) }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsTheTabOnADesktop() {
        val file = magpieLunaSnapshot("chats-desktop", widthDp = 1100, heightDp = 1500) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { MagpieChatsView(ChatsSamples.reply) }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsAnEmptyPeriod() {
        val file = magpieLunaSnapshot("chats-empty", heightDp = 700) {
            Column(Modifier.padding(16.dp)) { MagpieChatsView(ChatsReply(days = 1)) }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsAChatsDetail() {
        val file = magpieLunaSnapshot("chats-detail", heightDp = 1200) {
            Column(Modifier.fillMaxWidth().background(Theme[colors][surface]).padding(20.dp)) {
                val palette = (0 until 7).map { chatsSeriesColor(it) }
                MagpieChatsDetail(ChatsSamples.tripPlan, ChatsSamples.reply, palette[0]) { name ->
                    palette[ChatsSamples.tripPlan.models.indexOfFirst { it.name == name }.coerceAtLeast(0) % palette.size]
                }
            }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsTheUsageSheetSection() {
        for (dark in listOf(false, true)) {
            val file = magpieLunaSnapshot("chats-usage-section-${if (dark) "dark" else "light"}", heightDp = 620, dark = dark) {
                Column(Modifier.fillMaxWidth().background(Theme[colors][surface]).padding(20.dp)) {
                    MagpieChatsUsageSection(ChatsMatch(ChatsSamples.tripPlan, exact = true))
                }
            }
            assertTrue(file.length() > 1000)
        }
        val estimate = magpieLunaSnapshot("chats-usage-section-estimate", heightDp = 420) {
            Column(Modifier.fillMaxWidth().background(Theme[colors][surface]).padding(20.dp)) {
                MagpieChatsUsageSection(ChatsMatch(ChatsSamples.estimate, exact = false))
            }
        }
        assertTrue(estimate.length() > 1000)
    }

    @Test
    fun drawsTheUsageSheetWithTheSection() {
        val state = UsageSheetState(
            totals = SessionTotals(inputTokens = 182_000, outputTokens = 38_000, cacheReadTokens = 1_240_000, apiCalls = 64, estimatedCostUsd = 1.9, model = "model-alpha"),
            magpie = ChatsMatch(ChatsSamples.tripPlan, exact = true),
        )
        val file = magpieLunaSnapshot("chats-usage-sheet", heightDp = 1300) {
            CompositionLocalProvider(LocalDesktopLayout provides false) {
                UsageSheetView(visible = true, state = state, live = null, onDismiss = {})
            }
        }
        assertTrue(file.length() > 1000)
    }
}
