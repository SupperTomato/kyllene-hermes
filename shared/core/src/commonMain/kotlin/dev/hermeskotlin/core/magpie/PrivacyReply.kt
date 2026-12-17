package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The Privacy tab's replies: `privacy?days=7` (what Magpie masked before a request left for an AI vendor, per kind,
// app and provider, per day, and how masking is set up) and `privacy-more?days=7` (the day-by-hour grid, the
// period before for trends, per-app rows). Counts and kinds only: the plugin never passes a masked value on.

/** The ranges the routes know, in days. */
enum class PrivacyRange(val days: Int) { Week(7), Month(30) }

@Serializable
data class PrivacyReply(
    /** The first day Magpie has masking records for (YYYY-MM-DD). */
    val since: String = "",
    /** The name Hermes shows up as in Magpie (it uses the OpenAI SDK). */
    @SerialName("hermes_client") val hermesClient: String = "",
    val setup: PrivacySetup? = null,
    @SerialName("dashboard_url") val dashboardUrl: String = "",
    /** Null when the summary couldn't be read. */
    val totals: PrivacyTotals? = null,
    val series: List<PrivacyDay> = emptyList(),
    /** Masked values by local hour of day over the range (24 when known). */
    val hours: List<Long> = emptyList(),
    val kinds: List<PrivacyKind> = emptyList(),
    val clients: List<PrivacyClient> = emptyList(),
    val providers: List<PrivacyProvider> = emptyList(),
    val checked: List<PrivacyChecked> = emptyList(),
    /** Different values by how they were found: `known`, `model`, `rule`. */
    val by: PrivacyFoundBy = PrivacyFoundBy(),
    @SerialName("fetched_at") val fetchedAt: String? = null,
) {
    val hermesName: String get() = hermesClient.ifBlank { "OpenAI" }
    val hermes: PrivacyClient? get() = clients.firstOrNull { it.hermes }
}

@Serializable
data class PrivacyTotals(
    /** Values masked: each time a private value was swapped for a placeholder. */
    val n: Long = 0,
    val distinct: Long = 0,
    val requests: Long = 0,
    @SerialName("put_back") val putBack: Long = 0,
    @SerialName("not_put_back") val notPutBack: Long = 0,
    /** Requests held back (not sent at all). */
    val blocked: Long = 0,
) {
    /** The share of placeholders the replies swapped back; null when none came back either way. */
    val putBackShare: Double? get() = (putBack + notPutBack).takeIf { it > 0 }?.let { putBack.toDouble() / it }
}

@Serializable
data class PrivacyDay(val day: String = "", val requests: Long = 0, val n: Long = 0, val distinct: Long = 0)

@Serializable
data class PrivacyKind(
    /** The kind's id (`PERSON`, `API_KEY`…), the key into [PrivacyPrevious.kinds]. */
    val name: String = "",
    val label: String = "",
    val n: Long = 0,
    val distinct: Long = 0,
    val secret: Boolean = false,
)

@Serializable
data class PrivacyClient(val name: String = "", val n: Long = 0, val hermes: Boolean = false)

@Serializable
data class PrivacyProvider(val name: String = "", val n: Long = 0)

@Serializable
data class PrivacyChecked(
    val name: String = "",
    val looked: Long = 0,
    val masked: Long = 0,
    val rules: Long = 0,
    val hermes: Boolean = false,
)

@Serializable
data class PrivacyFoundBy(val known: Long = 0, val model: Long = 0, val rule: Long = 0) {
    val total: Long get() = known + model + rule
}

@Serializable
data class PrivacySetup(
    val secrets: Boolean = false,
    val personal: Boolean = false,
    val model: PrivacyModel = PrivacyModel(),
    /** How many extra words are masked, never masked (exceptions), and own patterns: counts only. */
    val words: Long = 0,
    val allow: Long = 0,
    val rules: Long = 0,
    /** Kinds that warn or block instead of being masked. */
    val actions: List<PrivacyAction> = emptyList(),
    /** The model requests that masking would change go to unmasked instead; blank when off. */
    @SerialName("route_to") val routeTo: String = "",
    /** Providers set to take requests as written. */
    val unmasked: List<String> = emptyList(),
    val images: PrivacyImages = PrivacyImages(),
) {
    /** Nothing is masked at all. */
    val off: Boolean get() = !secrets && !personal && words == 0L
}

@Serializable
data class PrivacyModel(val on: Boolean = false, val name: String = "", val auto: Boolean = false, val device: String = "")

@Serializable
data class PrivacyImages(val on: Boolean = false, val reader: String = "", val strict: Boolean = false)

@Serializable
data class PrivacyAction(val kind: String = "", val action: String = "")

@Serializable
data class PrivacyMore(
    /** Days of the range Magpie has records for. */
    @SerialName("covered_days") val coveredDays: Int = 0,
    /** Null when the grid couldn't be read. */
    val grid: List<PrivacyGridDay>? = null,
    val previous: PrivacyPrevious? = null,
    val apps: List<PrivacyApp> = emptyList(),
    val peak: PrivacyPeak? = null,
    @SerialName("fetched_at") val fetchedAt: String? = null,
) {
    /**
     * The grid's values by day and hour; null where there's nothing to know: days before Magpie kept records and,
     * on the last day (today), hours after [hourNow].
     */
    fun cells(hourNow: Int?): List<List<Long?>> {
        val rows = grid.orEmpty()
        return rows.mapIndexed { i, row ->
            List(24) { h ->
                val future = i == rows.lastIndex && hourNow != null && h > hourNow
                if (!row.known || future) null else row.hours.getOrElse(h) { 0 }
            }
        }
    }
}

@Serializable
data class PrivacyGridDay(val day: String = "", val hours: List<Long> = emptyList(), val known: Boolean = false)

@Serializable
data class PrivacyPrevious(
    val n: Long = 0,
    @SerialName("not_put_back") val notPutBack: Long = 0,
    /** Values masked per kind id in the period before. */
    val kinds: Map<String, Long> = emptyMap(),
    /** Values masked per app in the period before. */
    val agents: Map<String, Long> = emptyMap(),
    @SerialName("days_covered") val daysCovered: Int = 0,
)

@Serializable
data class PrivacyApp(
    val name: String = "",
    val n: Long = 0,
    /** The period before; null when the app wasn't seen then. */
    val before: Long? = null,
    val series: List<Long> = emptyList(),
    /** Requests masking checked, those with something to mask, and those only the pattern rules masked. */
    val looked: Long = 0,
    val masked: Long = 0,
    val rules: Long = 0,
    val hermes: Boolean = false,
) {
    /** The share of checked requests that had something to mask; null when none were checked. */
    val maskedShare: Double? get() = looked.takeIf { it > 0 }?.let { masked.toDouble() / it }
}

@Serializable
data class PrivacyPeak(val day: String = "", val hour: Int = 0, val n: Long = 0)

/**
 * Per-day rates against the period before: only days Magpie has records for count, on either side, so a range
 * that began mid-way isn't read as a drop.
 */
data class PrivacyTrend(val nowDays: Int, val beforeDays: Int, val days: Int) {
    /** The period before had records on every day. */
    val full: Boolean get() = beforeDays >= days

    /** [now] and [before] per day; null when there's no before to compare with. */
    fun rates(now: Long, before: Long?): Pair<Double, Double>? =
        if (before == null || before <= 0 || nowDays <= 0 || beforeDays <= 0) null
        else now.toDouble() / nowDays to before.toDouble() / beforeDays

    /** The per-day change as a fraction (0.25 = a quarter more a day); null without a before. */
    fun change(now: Long, before: Long?): Double? = rates(now, before)?.let { (a, b) -> a / b - 1 }

    /** Numbers so small a percentage only alarms: shown as what it was before instead. */
    fun small(now: Long, before: Long?): Boolean = rates(now, before) != null && before!! < 100 && now < 1000
}

/** The trend for [more] over a range of [days]; null without a period before. */
fun privacyTrendOf(more: PrivacyMore?, days: Int): PrivacyTrend? {
    val previous = more?.previous ?: return null
    if (previous.daysCovered <= 0 || more.coveredDays <= 0) return null
    return PrivacyTrend(more.coveredDays, previous.daysCovered, days)
}

/** A slice of the kinds chart: one kind, or the rest together ([rest]). */
data class PrivacyKindSlice(
    val key: String,
    val label: String,
    val n: Long,
    val distinct: Long = 0,
    val secret: Boolean = false,
    val rest: Boolean = false,
)

/** The [top] most masked kinds, then everything else as one slice when there's more. */
fun privacyKindSlices(kinds: List<PrivacyKind>, top: Int = 7): List<PrivacyKindSlice> {
    val sorted = kinds.sortedByDescending { it.n }
    val shown = sorted.take(top).map { PrivacyKindSlice(it.name, it.label.ifBlank { it.name }, it.n, it.distinct, it.secret) }
    val rest = sorted.drop(top).sumOf { it.n }
    return if (rest > 0) shown + PrivacyKindSlice("", "", rest, rest = true) else shown
}

/** A day the plugin wrote (`YYYY-MM-DD`) as year, month (1-12), day of month and weekday (1 Monday to 7); null if not one. */
data class PrivacyDate(val year: Int, val month: Int, val day: Int, val weekday: Int)

fun privacyDate(text: String): PrivacyDate? {
    val m = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(text.trim()) ?: return null
    val (y, mo, d) = m.destructured.toList().map { it.toInt() }
    if (mo !in 1..12 || d !in 1..31) return null
    // Days since 1970-01-01 (a Thursday), by the civil-from-days inverse.
    val yy = if (mo <= 2) y - 1 else y
    val era = (if (yy >= 0) yy else yy - 399) / 400
    val yoe = yy - era * 400
    val doy = (153 * (mo + (if (mo > 2) -3 else 9)) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    val epochDay = era.toLong() * 146_097 + doe - 719_468
    val weekday = (((epochDay + 3) % 7 + 7) % 7).toInt() + 1
    return PrivacyDate(y, mo, d, weekday)
}
