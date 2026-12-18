package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.ContextAgent
import dev.hermeskotlin.core.magpie.ContextChat
import dev.hermeskotlin.core.magpie.ContextHermes
import dev.hermeskotlin.core.magpie.ContextReply
import dev.hermeskotlin.core.magpie.ContextScore
import dev.hermeskotlin.core.magpie.ContextSession
import dev.hermeskotlin.core.magpie.ContextTag
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Context tab drawn from a made-up reply, phone light and dark and a desktop window. */
class MagpieContextSnapshotTest {

    private fun pair(a: String, b: Double) = JsonArray(listOf(JsonPrimitive(a), JsonPrimitive(b)))
    private fun point(i: Int, v: Double) = JsonArray(listOf(JsonPrimitive(1_797_000_000 + i * 60), JsonPrimitive(v)))

    private fun session(id: String, agent: String, peak: Double, window: Double, growth: Double, hermes: ContextChat? = null, compacts: Int = 0) = ContextSession(
        id = id,
        agent = agent,
        model = "group/model-a",
        first = "2026-12-15T08:00:00Z",
        last = "2026-12-16T0${id.last()}:00:00Z",
        requests = (peak / growth).toLong().coerceAtLeast(2),
        peak = peak,
        window = window,
        fill = if (window > 0) peak / window else null,
        latest = peak * 0.9,
        compacts = compacts,
        growth = growth,
        cache = 0.82,
        parts = listOf(pair("system", 9000.0), pair("tools", 14_000.0), pair("chat", peak * 0.6), pair("results", peak * 0.25), pair("memory", 900.0)),
        points = List(24) { i -> point(i, (12_000 + growth * i * 3).coerceAtMost(peak) * (if (compacts > 0 && i > 16) 0.5 else 1.0)) },
        hermes = hermes,
    )

    private val reply = ContextReply(
        days = 7,
        agents = listOf(
            ContextAgent(
                agent = "scripts", requests = 1400, sessions = 6, errors = 3, median = 42_000.0, p90 = 120_000.0, baseline = 18_000.0,
                window = 200_000.0, cache = 0.86, growth = 1900.0, peakFill = 0.78, compacts = 2, score = 86,
                shares = mapOf("system" to 0.08, "tools" to 0.12, "skills" to 0.04, "results" to 0.31, "chat" to 0.44, "upstream" to 0.01),
                scores = listOf(ContextScore("cache", 30, 30), ContextScore("lean", 21, 25), ContextScore("pace", 17, 25), ContextScore("reliable", 18, 20)),
                tags = listOf(ContextTag("cache-friendly", "good", 0.86), ContextTag("near-full", "warn", 0.78), ContextTag("compacts", "info", 2.0)),
            ),
            ContextAgent(
                agent = "claude", requests = 820, sessions = 9, median = 61_000.0, p90 = 150_000.0, baseline = 31_000.0, window = 200_000.0,
                cache = 0.93, growth = 2600.0, peakFill = 0.93, compacts = 5, score = 72,
                shares = mapOf("system" to 0.12, "tools" to 0.2, "files" to 0.22, "results" to 0.2, "chat" to 0.26),
                tags = listOf(ContextTag("heavy-start", "warn", 31_000.0), ContextTag("file-reader", "info", 0.22)),
            ),
            ContextAgent(agent = "acme-cli", requests = 40, sessions = 2, median = 4000.0, p90 = 9000.0, baseline = 2000.0, growth = 300.0, score = 41,
                tags = listOf(ContextTag("flaky", "bad", 0.08))),
        ),
        sessions = listOf(
            session("s-1", "scripts", 156_000.0, 200_000.0, 2100.0, ContextChat("chat-1", "Planning the garden"), compacts = 1),
            session("s-2", "scripts", 48_000.0, 200_000.0, 900.0, ContextChat("chat-2", "Weekly review")),
            session("s-3", "claude", 186_000.0, 200_000.0, 3100.0, compacts = 2),
            session("s-4", "claude", 90_000.0, 0.0, 1200.0),
            session("s-5", "acme-cli", 9000.0, 128_000.0, 400.0),
        ),
        totalSessions = 17,
        hermes = ContextHermes("scripts", 2, 2),
    )

    @Test
    fun drawsTheContextTab() {
        val phone = magpieLunaSnapshot("context-phone-light", heightDp = 3300, page = MagpieTab.Context) { MagpieContextView(reply) }
        val dark = magpieLunaSnapshot("context-phone-dark", heightDp = 3300, dark = true, page = MagpieTab.Context) { MagpieContextView(reply) }
        val wide = magpieLunaSnapshot("context-desktop", widthDp = 1100, heightDp = 1900) { MagpieContextView(reply) }
        listOf(phone, dark, wide).forEach { assertTrue(it.length() > 1000, "nothing drawn to $it") }
    }

    @Test
    fun drawsWithoutHermesAndEmpty() {
        val others = reply.copy(sessions = reply.sessions.map { it.copy(hermes = null) })
        val a = magpieLunaSnapshot("context-phone-no-hermes", heightDp = 1400) { MagpieContextView(others) }
        val b = magpieLunaSnapshot("context-phone-empty", heightDp = 500) { MagpieContextView(ContextReply()) }
        listOf(a, b).forEach { assertTrue(it.length() > 1000) }
    }
}
