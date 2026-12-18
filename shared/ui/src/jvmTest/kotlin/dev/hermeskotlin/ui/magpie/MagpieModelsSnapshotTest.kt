package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.ModelsEffort
import dev.hermeskotlin.core.magpie.ModelsFailure
import dev.hermeskotlin.core.magpie.ModelsGatewaySpeed
import dev.hermeskotlin.core.magpie.ModelsModel
import dev.hermeskotlin.core.magpie.ModelsProvider
import dev.hermeskotlin.core.magpie.ModelsReply
import dev.hermeskotlin.core.magpie.ModelsSample
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Models tab drawn from a made-up reply, phone light and dark and a desktop window. */
class MagpieModelsSnapshotTest {

    private fun model(i: Int, name: String, calls: Long, ttft: Double?, tps: Double?, per1k: Double?, errors: Long = 0) = ModelsModel(
        model = name.lowercase().replace(' ', '-'),
        name = name,
        calls = calls,
        errors = errors,
        canceled = if (i == 0) 3 else 0,
        tokens = calls * 38_000,
        cost = (per1k ?: 0.0) * calls / 1000,
        cacheHit = 0.6 + i * 0.05,
        ttftMs = ttft,
        tps = tps,
        errorRate = if (calls > 0) errors.toDouble() / calls else 0.0,
        costPer1k = per1k,
        sample = if (i == 5) 2 else 40,
        ttftP50 = ttft,
        ttftP90 = ttft?.times(2.2),
        msP50 = ttft?.times(5),
        msP90 = ttft?.times(11),
        tpsP50 = tps,
        tpsP90 = tps?.times(1.4),
        efforts = if (i == 0) listOf(ModelsEffort("high", 210), ModelsEffort("medium", 90)) else emptyList(),
        providers = listOf(ModelsProvider("acme", "Acme", calls * 3 / 4, errors, ttft, tps), ModelsProvider("globex", "Globex", calls / 4, 0, ttft?.times(1.3), tps?.times(0.8))),
        gateway = if (i == 0) listOf(ModelsGatewaySpeed("acme", "fast", 900.0, 74.0, 1200), ModelsGatewaySpeed("globex", "", 1300.0, 51.0, 300)) else emptyList(),
        trend = List(30) { d -> if (d % 6 == 4) 0.0 else (calls / 30.0 * (1 + 0.6 * sin((d + i) / 3.0))).coerceAtLeast(0.0) },
        recentErrors = if (errors > 0) listOf(
            ModelsFailure("2026-12-16T08:12:00Z", "429", "rate_limit", "Acme", "Too many requests for this account, try again later"),
            ModelsFailure("2026-12-15T21:40:00Z", "502", "upstream", "Globex", ""),
        ) else emptyList(),
    )

    private val reply = ModelsReply(
        days = 30,
        models = listOf(
            model(0, "Model A", 610, 1400.0, 62.0, 41.0, errors = 9),
            model(1, "Model B", 300, 2600.0, 88.0, 12.5),
            model(2, "Model C Long Name Preview", 140, 600.0, 140.0, 3.2, errors = 1),
            model(3, "Model D", 60, 4100.0, 31.0, 160.0),
            model(4, "Model E", 22, null, null, null),
            model(5, "Model F", 9, 900.0, 54.0, 0.4),
            model(6, "Model G", 4, 1200.0, 70.0, 7.0),
            model(7, "Model H", 2, 800.0, 45.0, 22.0),
        ),
        more = 3,
        sample = ModelsSample(1000, 1147),
        labels = List(30) { d -> if (d < 14) "Nov ${d + 17}" else "Dec ${(d - 13).toString().padStart(2, '0')}" },
    )

    @Test
    fun drawsTheModelsTab() {
        val phone = magpieLunaSnapshot("models-phone-light", heightDp = 3400, page = MagpieTab.Models) { MagpieModelsView(reply) }
        val dark = magpieLunaSnapshot("models-phone-dark", heightDp = 3400, dark = true, page = MagpieTab.Models) { MagpieModelsView(reply, picked = "model-c-long-name-preview") }
        val wide = magpieLunaSnapshot("models-desktop", widthDp = 1100, heightDp = 2300) { MagpieModelsView(reply) }
        listOf(phone, dark, wide).forEach { assertTrue(it.length() > 1000, "nothing drawn to $it") }
    }

    @Test
    fun drawsNoModels() {
        val file = magpieLunaSnapshot("models-phone-empty", heightDp = 500) { MagpieModelsView(ModelsReply(days = 7), notes = listOf("models: timed out")) }
        assertTrue(file.length() > 1000)
    }
}
