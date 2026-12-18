package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.TrafficDay
import dev.hermeskotlin.core.magpie.TrafficHeatReply
import dev.hermeskotlin.core.magpie.TrafficPeriod
import dev.hermeskotlin.core.magpie.TrafficRange
import dev.hermeskotlin.core.magpie.TrafficReply
import dev.hermeskotlin.core.magpie.TrafficSaved
import dev.hermeskotlin.core.magpie.TrafficSavings
import dev.hermeskotlin.core.magpie.TrafficShare
import dev.hermeskotlin.core.magpie.TrafficStack
import dev.hermeskotlin.core.magpie.TrafficStackKey
import dev.hermeskotlin.core.magpie.TrafficStacks
import dev.hermeskotlin.core.magpie.TrafficTotals
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Traffic tab drawn from made-up replies, phone light and dark and a desktop window. */
class MagpieTrafficSnapshotTest {

    private fun day(i: Int, calls: Long, before: Boolean = false) = TrafficDay(
        time = "2026-11-${(i + 17).toString().padStart(2, '0')}",
        label = when {
            before && i < 14 -> "Oct ${i + 18}"
            before -> "Nov ${(i - 13).toString().padStart(2, '0')}"
            i < 14 -> "Nov ${i + 17}"
            else -> "Dec ${(i - 13).toString().padStart(2, '0')}"
        },
        calls = calls,
        tokens = calls * 41_000,
        cost = calls * 0.031,
    )

    private val calls = List(30) { i -> if (i % 7 == 5) 0L else (40 + 30 * sin(i / 3.0) + i * 2).toLong() }

    private val reply = TrafficReply(
        days = 30,
        range = TrafficRange("2026-11-17", "2026-12-16", "2026-10-18", "2026-11-16"),
        current = TrafficPeriod(
            TrafficTotals(
                calls = calls.sum(), errors = 23, input = 3_100_000, output = 820_000, cacheRead = 41_000_000,
                cacheWrite = 2_400_000, reasoning = 210_000, tokens = 47_320_000, cost = 42.7, cacheHit = 0.88, ttftMs = 1840.0, tps = 63.0,
            ),
            calls.mapIndexed(::day),
        ),
        previous = TrafficPeriod(
            TrafficTotals(calls = 980, errors = 8, tokens = 39_000_000, cost = 51.2, cacheHit = 0.81, ttftMs = 2210.0),
            List(30) { day(it, 33, before = true) },
        ),
        models = listOf(
            TrafficShare("model-a", "Model A", calls.sum() * 55 / 100, 10, 24.1, 30_000_000, 420, 30.0, 24_000_000),
            TrafficShare("model-b", "Model B", calls.sum() * 25 / 100, 6, 12.0, 11_000_000, 380, 15.5, 10_000_000),
            TrafficShare("model-c", "Model C with a rather long name", calls.sum() * 12 / 100, 5, 4.4, 4_000_000, 0, 0.0, 0),
            TrafficShare("__other__", "2 more", calls.sum() * 8 / 100, 2, 2.2, 2_320_000, 180, 5.7, 5_000_000),
        ),
        providers = listOf(
            TrafficShare("acme", "Acme", calls.sum() * 7 / 10, 12, 30.0, 35_000_000, 700, 40.0, 30_000_000),
            TrafficShare("globex", "Globex", calls.sum() * 3 / 10, 11, 12.7, 12_320_000, 280, 11.2, 9_000_000),
        ),
        savings = TrafficSavings(
            net = 61.3, writeExtra = 3.1, cost = 42.7, withoutCache = 104.0, cacheRead = 41_000_000, pricedShare = 0.93,
            byModel = listOf(
                TrafficSaved("model-a", "Model A", 40.2, 30_000_000),
                TrafficSaved("model-b", "Model B", 18.0, 9_000_000),
                TrafficSaved("model-c", "Model C with a rather long name", 3.1, 1_900_000),
                TrafficSaved("model-d", "Model D", 0.01, 100_000),
            ),
        ),
    )

    private val stacks = TrafficStacks(
        model = TrafficStack(
            keys = listOf(
                TrafficStackKey("model-a", "Model A"), TrafficStackKey("model-b", "Model B"),
                TrafficStackKey("model-c", "Model C"), TrafficStackKey("__other__", "2 more"),
            ),
            days = calls.map { c ->
                JsonObject(
                    mapOf(
                        "model-a" to triple(c * 0.55), "model-b" to triple(c * 0.25),
                        "model-c" to triple(c * 0.12), "__other__" to triple(c * 0.08),
                    ),
                )
            },
        ),
    )

    private fun triple(calls: Double) = JsonArray(listOf(JsonPrimitive(calls), JsonPrimitive(calls * 41_000), JsonPrimitive(calls * 0.031)))

    private val heat = TrafficHeatReply(
        days = 30, method = "rows", requests = 1110, covered = 1110,
        cells = List(7) { d ->
            List(24) { h ->
                val v = if (h in 8..22 && d < 6) (10 + 8 * sin((h + d) / 2.0)).coerceAtLeast(0.0) else if (h in 1..5) 0.0 else 1.0
                listOf(v, v * 41_000, v * 0.03, 0.0)
            }
        },
    )

    @Test
    fun drawsTheTrafficTab() {
        val phone = magpieLunaSnapshot("traffic-phone-light", heightDp = 2900, page = MagpieTab.Traffic) { MagpieTrafficView(reply, heat = heat, stacks = stacks, fetchedAt = null) }
        val dark = magpieLunaSnapshot("traffic-phone-dark", heightDp = 2900, dark = true, page = MagpieTab.Traffic) { MagpieTrafficView(reply, heat = heat, stacks = null) }
        val wide = magpieLunaSnapshot("traffic-desktop", widthDp = 1100, heightDp = 1900) { MagpieTrafficView(reply, heat = heat, stacks = stacks) }
        listOf(phone, dark, wide).forEach { assertTrue(it.length() > 1000, "nothing drawn to $it") }
    }

    @Test
    fun drawsASparsePeriodWithoutABefore() {
        val sparse = reply.copy(
            days = 7,
            current = TrafficPeriod(reply.current.totals.copy(calls = 12, errors = 1, tokens = 490_000, cost = 0.37), List(7) { day(it, if (it == 2 || it == 5) 6 else 0) }),
            previous = TrafficPeriod(),
            models = listOf(
                TrafficShare("model-a", "Model A", 9, 1, 0.3, 400_000),
                TrafficShare("model-b", "Model B", 3, 0, 0.07, 90_000),
            ),
            savings = null,
        )
        val file = magpieLunaSnapshot("traffic-phone-sparse", heightDp = 2300) { MagpieTrafficView(sparse, days = 7, heat = null, heatError = "usage-heatmap: timed out") }
        assertTrue(file.length() > 1000)
    }
}
