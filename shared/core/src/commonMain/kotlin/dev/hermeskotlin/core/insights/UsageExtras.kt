package dev.hermeskotlin.core.insights

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One chat's stored totals as `GET /api/sessions` lists them (`StoredSessionRow`, plus the cache columns the
 * `sessions` row carries). The counts are the chat's whole life, not a period's.
 */
@Serializable
data class ChatTokenRow(
    val id: String,
    val title: String? = null,
    val preview: String? = null,
    val model: String? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    @SerialName("last_active") val lastActive: Double? = null,
    @SerialName("input_tokens") val inputTokens: Long? = null,
    @SerialName("output_tokens") val outputTokens: Long? = null,
    @SerialName("cache_read_tokens") val cacheReadTokens: Long? = null,
    @SerialName("cache_write_tokens") val cacheWriteTokens: Long? = null,
    @SerialName("estimated_cost_usd") val estimatedCostUsd: Double? = null,
    @SerialName("actual_cost_usd") val actualCostUsd: Double? = null,
) {
    /** Input, output and cache reads and writes together, as the chat's provider counted them. */
    val tokens: Long get() = (inputTokens ?: 0) + (outputTokens ?: 0) + (cacheReadTokens ?: 0) + (cacheWriteTokens ?: 0)

    /** What it cost: billed when the provider said, else the estimate; null when neither is known. */
    val cost: Double? get() = actualCostUsd?.takeIf { it > 0 } ?: estimatedCostUsd

    val activityAt: Double? get() = lastActive ?: startedAt

    val displayTitle: String?
        get() = title?.takeIf { it.isNotBlank() } ?: preview?.takeIf { it.isNotBlank() }?.lineSequence()?.first()
}

@Serializable
private data class ChatTokenPage(val sessions: List<ChatTokenRow> = emptyList())

/** A chat and its share of the listed chats' tokens (0–1). */
data class RankedChat(val chat: ChatTokenRow, val share: Double)

/** Reads what the Insights extras need beyond `api/analytics/usage`. */
class UsageExtrasApi(private val client: HttpClient) {

    /**
     * The chats active since [since] (epoch seconds) in [profile], newest activity first: pages of
     * `GET /api/sessions?order=recent` until one reaches back past [since], at most [maxPages] of them.
     */
    suspend fun chatsSince(url: GatewayUrl, profile: String?, since: Double, maxPages: Int = USAGE_EXTRAS_MAX_PAGES): ApiResult<List<ChatTokenRow>> {
        val out = mutableListOf<ChatTokenRow>()
        for (page in 0 until maxPages) {
            val result = apiCall {
                client.get(url.resolve("api/sessions")) {
                    parameter("limit", USAGE_EXTRAS_PAGE)
                    parameter("offset", page * USAGE_EXTRAS_PAGE)
                    parameter("order", "recent")
                    profile?.let { parameter("profile", it) }
                }
            }.map { it.body<ChatTokenPage>().sessions }
            val rows = when (result) {
                is ApiResult.Success -> result.value
                else -> return if (page == 0) result else ApiResult.Success(out)
            }
            out += rows.filter { (it.activityAt ?: 0.0) >= since }
            if (rows.size < USAGE_EXTRAS_PAGE || rows.any { (it.activityAt ?: since) < since }) break
        }
        return ApiResult.Success(out.distinctBy { it.id })
    }

    /** [InsightsApi.usage] for each of [profiles], for the all-profiles view; a profile that fails is left out. */
    suspend fun usageByProfile(insights: InsightsApi, url: GatewayUrl, days: Int, profiles: List<String>): Map<String, UsageReport> =
        profiles.associateWith { insights.usage(url, days, it) }
            .mapNotNull { (name, result) -> (result as? ApiResult.Success)?.value?.let { name to it } }
            .toMap()
}

internal const val USAGE_EXTRAS_PAGE = 100
internal const val USAGE_EXTRAS_MAX_PAGES = 10

/** The [limit] chats that used the most tokens, with their share of all of [chats]' tokens. */
fun rankChatsByTokens(chats: List<ChatTokenRow>, limit: Int = 10): List<RankedChat> {
    val total = chats.sumOf { it.tokens }.takeIf { it > 0 } ?: return emptyList()
    return chats.filter { it.tokens > 0 }.sortedByDescending { it.tokens }.take(limit)
        .map { RankedChat(it, it.tokens.toDouble() / total) }
}

/**
 * Tokens of the chats started on the day [hourOf] maps to an hour (0–23; null for another day), added up by the hour
 * each chat started. A chat's tokens are its whole life's, so a long chat counts in the hour it began.
 */
fun hourlyTokens(chats: List<ChatTokenRow>, hourOf: (Double) -> Int?): List<Long> {
    val hours = LongArray(24)
    for (chat in chats) {
        val hour = chat.startedAt?.let(hourOf) ?: continue
        if (hour in 0..23) hours[hour] += chat.tokens
    }
    return hours.toList()
}

/** Several profiles' reports as one: totals, days and models added up, tools and skills merged. */
fun combineUsageReports(reports: Collection<UsageReport>): UsageReport? {
    if (reports.isEmpty()) return null
    val days = reports.flatMap { it.daily }.groupBy { it.day }.map { (day, rows) ->
        UsageDay(
            day = day,
            inputTokens = rows.sumOf { it.inputTokens },
            outputTokens = rows.sumOf { it.outputTokens },
            cacheReadTokens = rows.sumOf { it.cacheReadTokens },
            estimatedCost = rows.sumOf { it.estimatedCost },
            actualCost = rows.sumOf { it.actualCost },
            sessions = rows.sumOf { it.sessions },
            apiCalls = rows.sumOf { it.apiCalls },
        )
    }.sortedBy { it.day }
    val models = reports.flatMap { it.byModel }.groupBy { it.model }.map { (model, rows) ->
        ModelUsage(
            model = model,
            inputTokens = rows.sumOf { it.inputTokens },
            outputTokens = rows.sumOf { it.outputTokens },
            estimatedCost = rows.sumOf { it.estimatedCost },
            sessions = rows.sumOf { it.sessions },
            apiCalls = rows.sumOf { it.apiCalls },
        )
    }.sortedByDescending { it.tokens }
    val totals = reports.map { it.totals }.let { t ->
        UsageTotals(
            input = t.sumOf { it.input },
            output = t.sumOf { it.output },
            cacheRead = t.sumOf { it.cacheRead },
            estimatedCost = t.sumOf { it.estimatedCost },
            actualCost = t.sumOf { it.actualCost },
            sessions = t.sumOf { it.sessions },
            apiCalls = t.sumOf { it.apiCalls },
        )
    }
    val tools = reports.flatMap { it.tools }.groupBy { it.tool }.map { (tool, rows) -> ToolUsage(tool, rows.sumOf { it.count }) }
    val skills = reports.flatMap { it.topSkills }.groupBy { it.skill }.map { (skill, rows) -> SkillUsage(skill, rows.sumOf { it.count }) }
    return UsageReport(
        daily = days,
        byModel = models,
        totals = totals,
        periodDays = reports.maxOf { it.periodDays },
        skillsBlock = SkillsBlock(skills.sortedByDescending { it.count }),
        tools = tools,
    )
}

/** The days as CSV: date, input, output and cache-read tokens, cost, chats and model calls; a header first. */
fun usageCsv(days: List<UsageDay>): String = buildString {
    append("date,input_tokens,output_tokens,cache_read_tokens,cost_usd,chats,api_calls\n")
    for (d in days) {
        append(d.day).append(',').append(d.inputTokens).append(',').append(d.outputTokens).append(',')
            .append(d.cacheReadTokens).append(',').append(csvMoney(d.cost)).append(',')
            .append(d.sessions).append(',').append(d.apiCalls).append('\n')
    }
}

private fun csvMoney(value: Double): String {
    val cents = kotlin.math.round(value * 10_000).toLong()
    val whole = cents / 10_000
    val frac = (kotlin.math.abs(cents) % 10_000).toString().padStart(4, '0')
    return "$whole.$frac"
}

/**
 * A month as a calendar, weeks Monday first: each cell the day's row from [days] (a day without use is an empty row
 * for that date), null before the 1st and after the last day. [firstEpochDay] is the month's 1st, [length] its days.
 */
fun usageCalendar(days: List<UsageDay>, firstEpochDay: Long, length: Int): List<List<UsageDay?>> {
    val byDay = days.associateBy { epochDayOf(it.day) }
    // 1970-01-01 was a Thursday: Monday is 0.
    val lead = (((firstEpochDay + 3) % 7) + 7) % 7
    val cells = List(lead.toInt()) { null } + (0 until length).map { i ->
        val day = firstEpochDay + i
        byDay[day] ?: UsageDay(day = isoDateOf(day))
    }
    return cells.chunked(7).map { week -> week + List(7 - week.size) { null } }
}

/** A spend or token budget against what's used: [fraction] of it used, and whether past [alertPercent] or over. */
data class UsageBudget(val used: Double, val budget: Double, val alertPercent: Int = 100) {
    val fraction: Double get() = if (budget <= 0) 0.0 else used / budget
    val over: Boolean get() = budget > 0 && used >= budget
    val alert: Boolean get() = budget > 0 && fraction * 100 >= alertPercent
}

/** The cost of the days from [fromIso] on (`YYYY-MM-DD`), e.g. the month so far. */
fun UsageReport.costSince(fromIso: String): Double = daily.filter { it.day >= fromIso }.sumOf { it.cost }

/** Tokens (input + output) used on [dayIso]. */
fun UsageReport.tokensOn(dayIso: String): Long = daily.filter { it.day == dayIso }.sumOf { it.tokens }
