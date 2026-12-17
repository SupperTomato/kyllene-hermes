package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

// The Voice tab's reply (`/voice`): speech-to-text, text-to-speech and live-voice providers on Magpie with their
// plans and credits, the voice models Magpie serves, Hermes's own voice setup (names only), its voice requests and
// 30 days of voice requests per provider. Named MagpieVoice… so they aren't taken for the app's own voice classes.

@Serializable
data class MagpieVoiceReply(
    val providers: List<MagpieVoiceProvider> = emptyList(),
    val models: MagpieVoiceModels = MagpieVoiceModels(),
    val requests: MagpieVoiceRequests? = null,
    val hermes: MagpieVoiceHermes? = null,
    val usage: MagpieVoiceUsage = MagpieVoiceUsage(),
)

/** One voice provider (a family: a provider's speech and speech-to-text entries share one account and one card). */
@Serializable
data class MagpieVoiceProvider(
    val id: String = "",
    val name: String = "",
    /** `speech`, `transcription`, `realtime`, `agent`. */
    val services: List<String> = emptyList(),
    val models: Int = 0,
    val off: Boolean = false,
    val accounts: Int = 0,
    @SerialName("accounts_failing") val accountsFailing: Int = 0,
    @SerialName("read_at") val readAt: String? = null,
    val plan: String = "",
    val used: Double? = null,
    val total: Double? = null,
    val left: Double? = null,
    val unit: String = "",
    /** Share of the credit used, 0..100; null for a provider without a meter. */
    val pct: Double? = null,
    @SerialName("resets_at") val resetsAt: String? = null,
    val notes: List<MagpieVoiceNote> = emptyList(),
    val error: String = "",
    val status: String = "none",
) {
    val state: MagpieVoiceStatus get() = MagpieVoiceStatus.of(status)
    val hasMeter: Boolean get() = pct?.takeIf { it.isFinite() } != null
}

@Serializable
data class MagpieVoiceNote(val label: String = "", val text: String = "", val value: Double? = null)

@Serializable
data class MagpieVoiceModels(
    val speech: List<MagpieVoiceModel> = emptyList(),
    val transcription: List<MagpieVoiceModel> = emptyList(),
    val realtime: List<MagpieVoiceModel> = emptyList(),
) {
    val total: Int get() = speech.size + transcription.size + realtime.size
}

@Serializable
data class MagpieVoiceModel(val id: String = "", val name: String = "", val owner: String = "")

/** Hermes's voice requests through Magpie in 30 days, per voice provider. */
@Serializable
data class MagpieVoiceRequests(
    val calls: Long = 0,
    val errors: Long = 0,
    @SerialName("by_provider") val byProvider: List<MagpieVoiceProviderCalls> = emptyList(),
    /** False when Hermes's requests were picked out of a shared key by client name. */
    @SerialName("scope_exact") val scopeExact: Boolean = true,
)

@Serializable
data class MagpieVoiceProviderCalls(
    val id: String = "",
    val name: String = "",
    val calls: Long = 0,
    val errors: Long = 0,
    val cost: Double? = null,
)

/** Hermes's voice settings, provider and model names only. */
@Serializable
data class MagpieVoiceHermes(
    val stt: MagpieVoiceSide = MagpieVoiceSide(),
    val tts: MagpieVoiceSide = MagpieVoiceSide(),
    val live: List<MagpieVoiceLive> = emptyList(),
    val mode: String = "",
    @SerialName("auto_tts") val autoTts: Boolean = false,
    @SerialName("streaming_stt") val streamingStt: String = "",
)

@Serializable
data class MagpieVoiceSide(
    val provider: String = "",
    val model: String = "",
    @SerialName("streaming_model") val streamingModel: String = "",
    @SerialName("via_magpie") val viaMagpie: Boolean = false,
    @SerialName("voice_set") val voiceSet: Boolean = false,
    val enabled: Boolean = true,
)

@Serializable
data class MagpieVoiceLive(
    val id: String = "",
    val name: String = "",
    val model: String = "",
    @SerialName("via_magpie") val viaMagpie: Boolean = false,
)

/** Voice requests per day (`days`, oldest first) per provider id, for the whole gateway and for Hermes. */
@Serializable
data class MagpieVoiceUsage(
    val days: List<String> = emptyList(),
    val gateway: Map<String, MagpieVoiceDaily> = emptyMap(),
    val hermes: Map<String, MagpieVoiceDaily> = emptyMap(),
)

@Serializable
data class MagpieVoiceDaily(val calls: List<Long> = emptyList(), val cost: Double = 0.0)

/** A provider's credit state, as the plugin rates it. */
enum class MagpieVoiceStatus(val bad: Boolean) {
    Bad(true), Warn(false), Empty(true), Error(true), Ok(false), Info(false), Unknown(false), None(false);

    val needsAttention: Boolean get() = bad || this == Warn

    companion object {
        fun of(status: String): MagpieVoiceStatus = when (status.lowercase()) {
            "bad" -> Bad
            "warn" -> Warn
            "empty" -> Empty
            "error" -> Error
            "ok" -> Ok
            "info" -> Info
            "none" -> None
            else -> Unknown
        }
    }
}

/** What the tab shows: every provider, or those offering one service. */
enum class MagpieVoiceFilter { All, Speech, Transcription, Realtime }

/** The providers offering [filter]'s service (live voice counting voice agents too). */
fun List<MagpieVoiceProvider>.magpieVoiceMatching(filter: MagpieVoiceFilter): List<MagpieVoiceProvider> = when (filter) {
    MagpieVoiceFilter.All -> this
    MagpieVoiceFilter.Speech -> filter { "speech" in it.services }
    MagpieVoiceFilter.Transcription -> filter { "transcription" in it.services }
    MagpieVoiceFilter.Realtime -> filter { "realtime" in it.services || "agent" in it.services }
}

/** The providers split as the tab shows them: with a credit meter, with a card, and without a feed. */
data class MagpieVoiceGroups(
    val gauges: List<MagpieVoiceProvider>,
    val cards: List<MagpieVoiceProvider>,
    val quiet: List<MagpieVoiceProvider>,
)

fun List<MagpieVoiceProvider>.magpieVoiceGroups(): MagpieVoiceGroups = MagpieVoiceGroups(
    gauges = filter { it.hasMeter },
    // Problems first; otherwise the plugin's order.
    cards = filter { !it.hasMeter && it.state != MagpieVoiceStatus.None }.sortedByDescending { it.state.bad },
    quiet = filter { it.state == MagpieVoiceStatus.None },
)

/** Epoch milliseconds of an ISO 8601 time the plugin wrote, or null. */
@OptIn(ExperimentalTime::class)
fun magpieVoiceMillis(iso: String?): Long? {
    val text = iso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return (runCatching { Instant.parse(text) }.getOrNull() ?: runCatching { Instant.parse(text + "Z") }.getOrNull())
        ?.toEpochMilliseconds()
}

/** The provider with a meter whose credit resets soonest after [nowMs], with that time. */
fun List<MagpieVoiceProvider>.magpieVoiceNextReset(nowMs: Long): Pair<MagpieVoiceProvider, Long>? =
    filter { it.hasMeter }
        .mapNotNull { p -> magpieVoiceMillis(p.resetsAt)?.takeIf { it > nowMs }?.let { p to it } }
        .minByOrNull { it.second }

/**
 * Where this month's credit is heading: [elapsed] share of the month gone, the share [projected] to be used by the
 * reset at this pace (percent), and when it [runsOutMs] when that's before the reset.
 */
data class MagpieVoiceBurn(val elapsed: Double, val projected: Double, val resetMs: Long, val runsOutMs: Long?)

/**
 * The provider's pace: share used against share of the month gone, a monthly allowance that started one month
 * before its reset assumed. Null without a meter or a reset ahead, or too early in the month to tell.
 */
fun MagpieVoiceProvider.magpieVoiceBurn(nowMs: Long): MagpieVoiceBurn? {
    val used = pct?.takeIf { it.isFinite() } ?: return null
    val reset = magpieVoiceMillis(resetsAt) ?: return null
    if (reset <= nowMs) return null
    val start = magpieVoiceMonthBefore(reset)
    val elapsed = (nowMs - start).toDouble() / (reset - start).toDouble()
    if (!(elapsed > 0.03 && elapsed < 1)) return null
    val projected = used / elapsed
    val runsOut = if (projected > 100) start + ((nowMs - start) * (100 / max(used, 0.01))).toLong() else null
    return MagpieVoiceBurn(elapsed, projected, reset, runsOut)
}

/** The same day and time one calendar month before [ms] (UTC), the day kept within the shorter month. */
fun magpieVoiceMonthBefore(ms: Long): Long {
    val dayMs = 86_400_000L
    val days = ms.floorDiv(dayMs)
    val time = ms - days * dayMs
    val (y, m, d) = civil(days)
    val (py, pm) = if (m == 1) y - 1 to 12 else y to m - 1
    val pd = minOf(d, monthLength(py, pm))
    return epochDay(py, pm, pd) * dayMs + time
}

// Howard Hinnant's days-from-civil and back, so this needs no date library.
private fun civil(epochDay: Long): Triple<Long, Int, Int> {
    val z = epochDay + 719_468
    val era = z.floorDiv(146_097L)
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
    val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
    return Triple(yoe + era * 400 + if (m <= 2) 1 else 0, m, d)
}

private fun epochDay(year: Long, month: Int, day: Int): Long {
    val y = if (month <= 2) year - 1 else year
    val era = y.floorDiv(400L)
    val yoe = y - era * 400
    val mp = (month + 9) % 12
    val doy = (153 * mp + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097 + doe - 719_468
}

private fun monthLength(year: Long, month: Int): Int = when (month) {
    2 -> if ((year % 4 == 0L && year % 100 != 0L) || year % 400 == 0L) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}

/** Whose voice requests the chart shows. */
enum class MagpieVoiceWho { Gateway, Hermes }

/**
 * The usage chart: the [days] shown (from the first with requests, at least a week), [skipped] empty days before
 * them, each provider's requests per shown day busiest first ([series], id to counts), [total] and [cost].
 */
data class MagpieVoiceChart(
    val days: List<String>,
    val skipped: Int,
    val series: List<Pair<String, List<Long>>>,
    val total: Long,
    val cost: Double,
)

/** Whose requests to show first: the whole gateway's when it has any (or Hermes has none), else Hermes's. */
fun MagpieVoiceUsage.magpieVoiceDefaultWho(): MagpieVoiceWho =
    if (gateway.isNotEmpty() || hermes.isEmpty()) MagpieVoiceWho.Gateway else MagpieVoiceWho.Hermes

/** Whether any voice request went through Magpie in the window, from anyone. */
val MagpieVoiceUsage.magpieVoiceAny: Boolean get() = days.isNotEmpty() && (gateway.isNotEmpty() || hermes.isNotEmpty())

fun MagpieVoiceUsage.magpieVoiceChart(who: MagpieVoiceWho): MagpieVoiceChart {
    val all = days
    val first = all.indices.firstOrNull { i -> (gateway.values + hermes.values).any { (it.calls.getOrNull(i) ?: 0) > 0 } } ?: -1
    val from = if (first < 0) 0 else minOf(first, max(0, all.size - 7))
    val shown = all.drop(from)
    val src = if (who == MagpieVoiceWho.Gateway) gateway else hermes
    val series = src.entries
        .map { (id, daily) -> id to shown.indices.map { daily.calls.getOrNull(from + it) ?: 0L } }
        .sortedByDescending { (_, calls) -> calls.sum() }
    return MagpieVoiceChart(
        days = shown,
        skipped = from,
        series = series,
        total = series.sumOf { it.second.sum() },
        cost = src.values.sumOf { it.cost },
    )
}
