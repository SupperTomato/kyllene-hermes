package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.magpie.AgentsApp
import dev.hermeskotlin.core.magpie.AgentsAppReply
import dev.hermeskotlin.core.magpie.AgentsAppSession
import dev.hermeskotlin.core.magpie.AgentsAppTotals
import dev.hermeskotlin.core.magpie.AgentsCodingAgent
import dev.hermeskotlin.core.magpie.AgentsCount
import dev.hermeskotlin.core.magpie.AgentsDay
import dev.hermeskotlin.core.magpie.AgentsKey
import dev.hermeskotlin.core.magpie.AgentsKeyPeriod
import dev.hermeskotlin.core.magpie.AgentsModelUse
import dev.hermeskotlin.core.magpie.AgentsPart
import dev.hermeskotlin.core.magpie.AgentsReply
import dev.hermeskotlin.core.magpie.AgentsRoute
import dev.hermeskotlin.core.magpie.AgentsSession
import dev.hermeskotlin.core.magpie.AgentsSessionInfo
import dev.hermeskotlin.core.magpie.AgentsTotals
import dev.hermeskotlin.core.magpie.AgentsTranscript
import dev.hermeskotlin.core.magpie.AgentsVia
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

/** The Agents tab drawn from synthetic replies, on a phone (light and dark) and a desktop window. */
class MagpieAgentsSnapshotTest {

    private val now = Clock.System.now()
    private fun ago(minutes: Int) = (now - minutes.minutes).toString()

    private val reply = AgentsReply(
        days = 7,
        dashboardUrl = "http://magpie.example:3430",
        hermesNote = "Hermes reports itself as “OpenAI” (it uses the OpenAI SDK); other apps on that SDK are counted with it.",
        totals = AgentsTotals(calls = 4210, cost = 18.42, tokens = 52_300_000, keys = 4, keysUsed = 3),
        apps = listOf(
            AgentsApp("openai", "OpenAI", ago(3), hermes = true, hermesExact = false, calls = 2400, errors = 12, tokens = 31_000_000, cost = 9.1, sessions = 14),
            AgentsApp("acme-code", "Acme Code", ago(40), calls = 1300, errors = 60, tokens = 17_000_000, cost = 7.8, sessions = 9),
            AgentsApp("widget-cli", "widget-cli", ago(600), calls = 480, errors = 0, tokens = 4_100_000, cost = 1.4, sessions = 3),
            AgentsApp("tiny", "Tiny Tool", ago(3000), calls = 30, errors = 0, tokens = 200_000, cost = 0.12),
        ),
        keys = listOf(
            AgentsKey("k1", "hermes-main", "mgp_…a1b2", hermes = true, today = 1.2, month = 31.0, total = 220.5, period = AgentsKeyPeriod(2400, 9.1)),
            AgentsKey("k2", "laptop", "mgp_…c3d4", lan = true, today = 0.4, month = 12.0, total = 80.0, period = AgentsKeyPeriod(1300, 7.8)),
            AgentsKey("k3", "ci-runner", "", today = null, month = 0.5, total = 3.0, period = AgentsKeyPeriod(510, 1.52)),
            AgentsKey("k4", "old-key", "mgp_…ffff", total = 0.9, period = null),
        ),
        agents = listOf(
            AgentsCodingAgent("acme-code", "Acme Code", "sub", "2.1.0", "2.2.0", update = true, routes = listOf(AgentsRoute("model", "model-a"), AgentsRoute("small", "model-b"))),
            AgentsCodingAgent("widget-cli", "widget-cli", "providers:2", "0.9.3", routes = listOf(AgentsRoute("model", "acme/model-c"))),
            AgentsCodingAgent("other", "Other Agent", "chatgpt", "1.0.0"),
            AgentsCodingAgent("idle-one", "Idle One", "", "3.4"),
        ),
        sessions = listOf(
            AgentsSession(
                key = "acme-code:aaaa1111", agent = "acme-code", short = "aaaa1111", app = "Acme Code", calls = 220, errors = 3, tokens = 4_400_000, cost = 3.21,
                title = "Refactor the widget parser", project = "widgets", start = ago(300), last = ago(45), minutes = 255.0,
                models = listOf(AgentsModelUse("model-a", 2.9, 4_000_000), AgentsModelUse("model-b", 0.31, 400_000)),
                via = listOf(AgentsVia("acme", "high", 200), AgentsVia("other-cloud", "", 20)), transcript = true,
            ),
            AgentsSession(
                key = "openai:bbbb2222", agent = "openai", short = "bbbb2222", app = "OpenAI", calls = 140, tokens = 2_000_000, cost = 1.75,
                title = "Plan the trip", hermesChat = true, hermes = true, start = ago(900), last = ago(10), minutes = 890.0,
            ),
            AgentsSession(key = "openai:cccc3333", agent = "openai", short = "cccc3333", app = "OpenAI", calls = null, tokens = 300_000, cost = 0.4, last = ago(2000), minutes = 0.5),
            AgentsSession(key = "widget-cli:dddd4444", agent = "widget-cli", short = "dddd4444", app = "widget-cli", calls = 12, tokens = 90_000, cost = 0.05, title = "Plan the trip", last = ago(4000), minutes = 12.0),
        ),
        sessionInfo = AgentsSessionInfo(count = 38, medianTokens = 120_000.0, p90Tokens = 2_100_000.0, perDay = listOf(3, 6, 4, 8, 5, 7, 5), readsOff = true),
    )

    private val app = AgentsAppReply(
        id = "acme-code",
        days = 7,
        series = (0 until 14).map { AgentsDay(label = "Dec ${it + 1}", calls = (40L + (it * 37) % 90), errors = if (it == 9) 3 else 0) },
        models = listOf(
            AgentsCount(name = "model-a", calls = 800), AgentsCount(name = "model-b", calls = 300), AgentsCount(name = "model-c", calls = 120),
            AgentsCount(name = "model-d", calls = 50), AgentsCount(name = "model-e", calls = 20), AgentsCount(name = "model-f", calls = 10),
        ),
        keys = listOf(AgentsCount("k2", "laptop", 1200, 7.0), AgentsCount("k3", "ci-runner", 100, 0.8)),
        providers = listOf(AgentsCount(name = "acme", calls = 1100), AgentsCount(name = "other-cloud", calls = 200)),
        sessions = listOf(
            AgentsAppSession("acme-code:aaaa1111", "aaaa1111", ago(45), "Refactor the widget parser", 4_400_000, 3.21),
            AgentsAppSession("acme-code:eeee5555", "eeee5555", ago(3000), "", 800_000, 0.6),
        ),
        totals = AgentsAppTotals(calls = 1300, errors = 60, tokens = 17_000_000, cost = 7.8, cacheHit = 0.42),
        sessionCount = 9,
    )

    private val talk = MagpieAgentsTalk(
        reply = AgentsTranscript(
            key = "acme-code:aaaa1111",
            parts = listOf(
                AgentsPart("user", "Split the parser into a tokenizer and a tree builder, keep the tests green."),
                AgentsPart("assistant", "Done: the tokenizer lives in lexer.kt now and the builder takes its tokens. All 42 tests pass.", clipped = true),
            ),
            cut = true,
            note = "E-mail addresses and key-like strings are hidden; long messages are shortened.",
        ),
    )

    @Test
    fun drawsThePhoneInLight() {
        val file = magpieLunaSnapshot("agents-phone-light", 360, 3000, page = MagpieTab.Agents) { MagpieTabScroll { MagpieAgentsView(reply) } }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsThePhoneInDark() {
        val file = magpieLunaSnapshot("agents-phone-dark", 360, 3000, dark = true, page = MagpieTab.Agents) { MagpieTabScroll { MagpieAgentsView(reply) } }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsTheDesktop() {
        val file = magpieLunaSnapshot("agents-desktop", 1100, 1800) { MagpieTabScroll { MagpieAgentsView(reply) } }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsAnEmptyReply() {
        val file = magpieLunaSnapshot("agents-empty", 360, 1400) { MagpieTabScroll { MagpieAgentsView(AgentsReply(days = 1)) } }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsAnAppAndASession() {
        val file = magpieLunaSnapshot("agents-detail", 360, 1900) {
            Column(Modifier.padding(16.dp)) {
                MagpieAgentsAppView(reply.apps[1], app, magpieSeriesColor(2), reply.dashboardUrl)
            }
        }
        assertTrue(file.length() > 1000)
        val session = magpieLunaSnapshot("agents-session", 360, 1100, dark = true) {
            Column(Modifier.padding(16.dp)) {
                MagpieAgentsSessionView(reply.sessions[0], talk, onToggleTalk = {}, onCopy = {})
            }
        }
        assertTrue(session.length() > 1000)
    }
}
