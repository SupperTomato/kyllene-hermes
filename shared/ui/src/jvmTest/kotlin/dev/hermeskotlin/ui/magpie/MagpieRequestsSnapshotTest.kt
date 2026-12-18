package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.magpie.RequestsCandidate
import dev.hermeskotlin.core.magpie.RequestsFacet
import dev.hermeskotlin.core.magpie.RequestsFacets
import dev.hermeskotlin.core.magpie.RequestsFilter
import dev.hermeskotlin.core.magpie.RequestsMasked
import dev.hermeskotlin.core.magpie.RequestsReply
import dev.hermeskotlin.core.magpie.RequestsRow
import dev.hermeskotlin.core.magpie.RequestsStatus
import dev.hermeskotlin.core.magpie.RequestsTotals
import dev.hermeskotlin.core.magpie.RequestsTrace
import dev.hermeskotlin.core.magpie.RequestsTraceReply
import dev.hermeskotlin.core.magpie.RequestsTry
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.surface
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/** Synthetic request log replies, shaped like the plugin's. */
@OptIn(ExperimentalTime::class)
internal object RequestsSamples {
    private val now = Clock.System.now()
    private fun ago(minutes: Int) = (now - minutes.minutes).toString()

    private val models = listOf("Model Alpha" to "model-alpha", "Model Beta" to "model-beta", "Model Gamma" to "model-gamma")
    private val providers = listOf("acme", "globex", "initech")

    val rows: List<RequestsRow> = (0 until 14).map { i ->
        val (name, id) = models[i % models.size]
        val failed = i == 3 || i == 9
        RequestsRow(
            t = ago(3 + i * 7),
            model = id,
            modelName = name,
            requested = "group/fast",
            served = id,
            input = 1_200L + i * 340,
            output = 400L + i * 90,
            cacheRead = 40_000L + i * 2_500,
            cacheWrite = if (i % 4 == 0) 3_000 else 0,
            reasoning = if (i % 3 == 0) 220 else 0,
            effort = if (i % 2 == 0) "high" else "",
            ms = if (i == 5) 34_000 else 1_800L + i * 610,
            ttftMs = 450L + i * 120,
            maskingMs = 20,
            status = JsonPrimitive(if (failed) 502 else if (i == 11) 499 else 200),
            cost = if (failed) null else 0.004 + i * 0.0031,
            priced = !failed,
            servedBy = providers[i % providers.size],
            access = "api",
            agent = "Hermes",
            keyName = "home",
            endpoint = "chat/completions",
            route = if (i == 6) "" else (900_000 + i).toString(),
            id = if (i == 6) "req-6" else "",
            errType = if (failed) "upstream_error" else "",
            err = if (failed) "The provider closed the connection." else "",
        )
    }

    val reply = RequestsReply(
        total = 1_284,
        rows = rows,
        facets = RequestsFacets(
            models = models.mapIndexed { i, (name, id) -> RequestsFacet(id, name, 600L - i * 200) },
            providers = providers.mapIndexed { i, p -> RequestsFacet(p, p.replaceFirstChar { it.uppercase() }, 700L - i * 200) },
        ),
        totals = RequestsTotals(calls = 1_284, errors = 17, retried = 9, canceled = 4, cost = 6.42, cacheHit = 0.873),
        dashboardUrl = "http://dashboard.example",
    )

    val trace = RequestsTraceReply(
        found = true,
        dashboardUrl = "http://dashboard.example",
        trace = RequestsTrace(
            model = "group/fast", served = "model-alpha", group = "fast", provider = "globex", ms = 4_200, ttftMs = 900, maskingMs = 120,
            masked = RequestsMasked(n = 6, distinct = 4, kinds = mapOf("EMAIL" to 2L, "PERSON" to 4L), by = mapOf("rule" to 4L, "model" to 2L)),
            tries = listOf(
                RequestsTry("acme", "model-alpha", JsonPrimitive(429), ms = 380, start = (now - 10.seconds).toString(), fail = "rate", error = "Too many requests for this account."),
                RequestsTry("globex", "model-alpha", JsonPrimitive(200), ms = 3_800, ttftMs = 600, start = (now - 10.seconds + 400.milliseconds).toString()),
            ),
            order = listOf(
                RequestsCandidate(1, "acme", "api", "pro", "Acme one", used = 97.0, pace = 1.6),
                RequestsCandidate(2, "globex", "api", "team", "Globex", used = 42.0, pace = 0.8),
                RequestsCandidate(3, "initech", "oauth", "", "Initech", used = null, pace = null),
            ),
        ),
    )
}

class MagpieRequestsSnapshotTest {

    private val longRows = RequestsSamples.reply.copy(rows = RequestsSamples.rows.map {
        it.copy(modelName = "Aurora Multilingual Reasoning Preview 2026-12", servedBy = "Northern Research Cloud Services")
    })

    @Test
    fun phoneViewport() {
        magpieLunaPhoneSnapshots(MagpieTab.Requests) {
            MagpieTabScroll { MagpieRequestsView(longRows) }
        }
    }

    @Test
    fun phoneViewportAtRequestList() {
        magpieLunaPhoneSnapshots(MagpieTab.Requests, name = "requests-list") {
            val listOffset = with(LocalDensity.current) { 1000.dp.roundToPx() }
            MagpieTabScroll(scroll = rememberScrollState(listOffset)) {
                MagpieRequestsView(longRows)
            }
        }
    }

    @Test
    fun drawsTheTabOnAPhoneLight() {
        val file = magpieLunaSnapshot("requests-phone-light", heightDp = 2600, page = MagpieTab.Requests) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { MagpieRequestsView(RequestsSamples.reply) }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsTheTabOnAPhoneDarkFiltered() {
        val file = magpieLunaSnapshot("requests-phone-dark", heightDp = 1500, dark = true, page = MagpieTab.Requests) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                MagpieRequestsView(RequestsSamples.reply, filter = RequestsFilter(status = RequestsStatus.Failed, days = 1), page = 2)
            }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsTheTabOnADesktop() {
        val file = magpieLunaSnapshot("requests-desktop", widthDp = 1100, heightDp = 1700) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { MagpieRequestsView(RequestsSamples.reply, message = "Copied 14 requests as CSV" to MagpieTone.Good) }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsAnEmptyFilteredPage() {
        val file = magpieLunaSnapshot("requests-empty", heightDp = 900) {
            Column(Modifier.padding(16.dp)) { MagpieRequestsView(RequestsReply(), filter = RequestsFilter(minCost = 1.0)) }
        }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun drawsARequestsDetailWithItsRoute() {
        val failed = RequestsSamples.rows[3]
        for ((name, row, trace) in listOf(
            Triple("requests-detail", RequestsSamples.rows[0], MagpieLoad(value = RequestsSamples.trace)),
            Triple("requests-detail-failed", failed, MagpieLoad(value = RequestsTraceReply(found = false, reason = "The dashboard keeps the newest routes of a day; this request is older."))),
            Triple("requests-detail-no-route", RequestsSamples.rows[6], null),
        )) {
            val file = magpieLunaSnapshot(name, heightDp = 1400) {
                Column(Modifier.fillMaxWidth().background(Theme[colors][surface]).padding(20.dp)) {
                    MagpieRequestsDetail(row, trace, RequestsSamples.reply.dashboardUrl)
                }
            }
            assertTrue(file.length() > 1000)
        }
    }
}
