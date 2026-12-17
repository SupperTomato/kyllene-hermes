package dev.hermeskotlin.core.insights

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UsageExtrasTest {

    private fun chat(id: String, tokens: Long, started: Double = 0.0, active: Double = started) =
        ChatTokenRow(id = id, inputTokens = tokens / 2, outputTokens = tokens - tokens / 2, startedAt = started, lastActive = active)

    @Test
    fun chatsAreRankedByAllTheirTokensWithTheirShare() {
        val rows = listOf(
            chat("a", 100),
            ChatTokenRow(id = "b", inputTokens = 100, outputTokens = 50, cacheReadTokens = 200, cacheWriteTokens = 50),
            chat("c", 0),
        )
        val ranked = rankChatsByTokens(rows)
        assertEquals(listOf("b", "a"), ranked.map { it.chat.id })
        assertEquals(400, ranked.first().chat.tokens)
        assertEquals(0.8, ranked.first().share, 1e-9)
        assertTrue(rankChatsByTokens(listOf(chat("z", 0))).isEmpty())
    }

    @Test
    fun todayByHourCountsEachChatInTheHourItStarted() {
        val rows = listOf(chat("a", 10, started = 3_600.0 * 9 + 5), chat("b", 20, started = 3_600.0 * 9 + 600), chat("c", 5, started = -1.0))
        val hours = hourlyTokens(rows) { seconds -> if (seconds < 0) null else (seconds / 3600).toInt() }
        assertEquals(24, hours.size)
        assertEquals(30, hours[9])
        assertEquals(30, hours.sum())
    }

    @Test
    fun profilesAddUpIntoOneReport() {
        val one = UsageReport(
            daily = listOf(UsageDay("2026-12-01", inputTokens = 10, outputTokens = 5, estimatedCost = 1.0, sessions = 1)),
            byModel = listOf(ModelUsage("m", inputTokens = 10, outputTokens = 5)),
            totals = UsageTotals(input = 10, output = 5, estimatedCost = 1.0, sessions = 1, apiCalls = 2),
            tools = listOf(ToolUsage("terminal", 3)),
        )
        val two = one.copy(
            daily = listOf(UsageDay("2026-12-01", inputTokens = 1, outputTokens = 1, estimatedCost = 0.5), UsageDay("2026-12-02", inputTokens = 4)),
            totals = UsageTotals(input = 5, output = 1, estimatedCost = 0.5, sessions = 2, apiCalls = 1),
        )
        val all = combineUsageReports(listOf(one, two))!!
        assertEquals(15, all.totals.input)
        assertEquals(3, all.totals.sessions)
        assertEquals(1.5, all.totals.cost, 1e-9)
        assertEquals(listOf("2026-12-01", "2026-12-02"), all.daily.map { it.day })
        assertEquals(17, all.daily.first().tokens)
        assertEquals(30, all.byModel.single().tokens)
        assertEquals(6, all.tools.single().count)
        assertNull(combineUsageReports(emptyList()))
    }

    @Test
    fun theDaysExportAsCsv() {
        val csv = usageCsv(listOf(UsageDay("2026-12-01", inputTokens = 10, outputTokens = 5, cacheReadTokens = 2, estimatedCost = 0.12346, sessions = 1, apiCalls = 3)))
        assertEquals("date,input_tokens,output_tokens,cache_read_tokens,cost_usd,chats,api_calls\n2026-12-01,10,5,2,0.1235,1,3\n", csv)
    }

    @Test
    fun theCalendarStartsOnMonday() {
        // 2026-12-01 is a Tuesday.
        val first = epochDayOf("2026-12-01")!!
        val weeks = usageCalendar(listOf(UsageDay("2026-12-03", inputTokens = 7)), first, 31)
        assertNull(weeks.first()[0])
        assertEquals("2026-12-01", weeks.first()[1]?.day)
        assertEquals(7, weeks.first()[3]?.tokens)
        assertTrue(weeks.all { it.size == 7 })
        assertEquals("2026-12-31", weeks.flatten().filterNotNull().last().day)
    }

    @Test
    fun aBudgetWarnsPastItsLineAndWhenOver() {
        assertTrue(UsageBudget(8.0, 10.0, 80).alert)
        assertTrue(!UsageBudget(7.9, 10.0, 80).alert)
        assertTrue(UsageBudget(10.0, 10.0).over)
        val report = UsageReport(daily = listOf(UsageDay("2026-11-30", estimatedCost = 5.0), UsageDay("2026-12-01", estimatedCost = 1.0, inputTokens = 3), UsageDay("2026-12-02", actualCost = 2.0)))
        assertEquals(3.0, report.costSince("2026-12-01"), 1e-9)
        assertEquals(3, report.tokensOn("2026-12-01"))
    }

    @Test
    fun chatsArePagedUntilOneIsOlderThanThePeriod() = runTest {
        val pages = mutableListOf<String>()
        val engine = MockEngine { request ->
            pages += request.url.parameters["offset"].orEmpty()
            val offset = request.url.parameters["offset"]?.toInt() ?: 0
            val rows = (0 until 100).joinToString(",") { i ->
                val active = 1_000.0 - offset - i
                """{"id":"s${offset + i}","last_active":$active,"input_tokens":1}"""
            }
            respond("""{"sessions":[$rows]}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val api = UsageExtrasApi(createHttpClient(engine))
        val result = api.chatsSince(GatewayUrl.parse("http://gw.test"), "bot", since = 850.0)
        val rows = (result as ApiResult.Success).value
        assertEquals(listOf("0", "100"), pages)
        assertEquals(151, rows.size)
        assertTrue(rows.all { (it.lastActive ?: 0.0) >= 850.0 })
    }
}
