package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.max

// The plugin's `/live` reply (Hermes's requests in flight, the gateway's queue and busy accounts, the rate limit,
// the last hour's problems, chats looping now) and its `/health` reply (failures, retries, cancellations and loops
// over 1 / 7 / 30 days), which the Live and Overview tabs read.

/** `/live`: what Hermes (and the rest of the gateway) asks Magpie right now. */
@Serializable
data class LiveReply(
    val schema: Int = 0,
    @SerialName("fetched_at") val fetchedAt: String? = null,
    /** False when Hermes has no Magpie endpoint set up; null when the reply doesn't say. */
    val configured: Boolean? = null,
    val filter: LiveFilter? = null,
    val hermes: LiveFlight = LiveFlight(),
    val others: LiveFlight = LiveFlight(),
    val gateway: LiveGateway = LiveGateway(),
    val lanes: List<LiveLane> = emptyList(),
    val limit: LiveLimit = LiveLimit(),
    val hour: LiveHour = LiveHour(),
    val recent: List<LiveEvent> = emptyList(),
    val loops: LiveLoops = LiveLoops(),
    val chats: List<LiveChat> = emptyList(),
    /** Readings of the last ten minutes: `[epoch ms, Hermes in flight, gateway in flight, waiting]`. */
    val samples: List<List<Double?>> = emptyList(),
) {
    /** The reading's samples (and its own counts at [fetchedAtMs]), oldest first, one per 1.5 s at most. */
    fun rolling(fetchedAtMs: Long?): List<LiveSample> {
        val out = mutableListOf<LiveSample>()
        fun add(at: Long, h: Int, g: Int, w: Int) {
            if (out.none { kotlin.math.abs(it.at - at) < 1500 }) out += LiveSample(at, h, g, w)
        }
        for (s in samples) {
            val at = s.getOrNull(0) ?: continue
            add(at.toLong(), (s.getOrNull(1) ?: 0.0).toInt(), (s.getOrNull(2) ?: 0.0).toInt(), (s.getOrNull(3) ?: 0.0).toInt())
        }
        if (fetchedAtMs != null) add(fetchedAtMs, hermes.count, gateway.inflight ?: 0, gateway.waiting ?: 0)
        out.sortBy { it.at }
        val start = (fetchedAtMs ?: out.lastOrNull()?.at ?: 0L) - LIVE_ROLL_MS
        return out.filter { it.at >= start }
    }
}

/** How the plugin picks Hermes's requests out of the gateway's, in words. */
@Serializable
data class LiveFilter(val how: String = "")

/** Requests in flight: how many, and the longest first. */
@Serializable
data class LiveFlight(val count: Int = 0, val inflight: List<LiveRequest> = emptyList())

/** One request in flight. [phase] is `waiting`, `thinking`, `answering`, `tool` or `working`. */
@Serializable
data class LiveRequest(
    val id: String = "",
    val phase: String = "working",
    @SerialName("phase_text") val phaseText: String = "",
    @SerialName("elapsed_ms") val elapsedMs: Long = 0,
    val model: String = "",
    @SerialName("provider_name") val providerName: String = "",
    val account: String = "",
    val attempt: Int = 1,
    val fallback: Boolean = false,
    @SerialName("ttft_ms") val ttftMs: Long? = null,
    val agent: String = "",
    /** `chat` or `client` when it's Hermes's, empty for another app's. */
    val match: String = "",
    val chat: String = "",
    val speed: LiveSpeed? = null,
)

/** A chat's output speed, tokens per second: [now], [avg], [peak] and a short [curve] of its last two minutes. */
@Serializable
data class LiveSpeed(
    val live: Boolean = false,
    val rated: Boolean = false,
    val now: Double = 0.0,
    val avg: Double = 0.0,
    val peak: Double = 0.0,
    val output: Long = 0,
    val curve: List<Double?> = emptyList(),
)

/** The whole gateway now: requests in flight, waiting for an account, MCP tool calls running. Null: unknown. */
@Serializable
data class LiveGateway(val inflight: Int? = null, val waiting: Int? = null, val tools: Int? = null)

/** An account Magpie sends requests to now: [busy] of [limit] parallel requests, [waiting] queued for it. */
@Serializable
data class LiveLane(
    @SerialName("provider_name") val providerName: String = "",
    val account: String = "",
    val busy: Int = 0,
    val waiting: Int = 0,
    val limit: Int? = null,
)

/** Whether Magpie holds Hermes's key back for sending too much too fast. */
@Serializable
data class LiveLimit(
    val known: Boolean = false,
    val limited: Boolean = false,
    @SerialName("key_name") val keyName: String = "",
)

/** The last hour (from the top of the previous one) for Hermes and the whole gateway. */
@Serializable
data class LiveHour(
    val since: String? = null,
    val hermes: LiveCounts = LiveCounts(),
    val gateway: LiveCounts = LiveCounts(),
    @SerialName("rows_read") val rowsRead: Int = 0,
    val complete: Boolean = true,
)

@Serializable
data class LiveCounts(
    val calls: Long = 0,
    val errors: Long = 0,
    val retried: Long = 0,
    val canceled: Long = 0,
    val loops: Long = 0,
    @SerialName("handed_on") val handedOn: Long = 0,
)

/** One request of the last hour that went wrong: [kind] is `loop`, `error`, `canceled`, `handed_on` or `retried`. */
@Serializable
data class LiveEvent(
    val id: String = "",
    val t: String? = null,
    val kind: String = "error",
    val status: Int? = null,
    val model: String = "",
    @SerialName("provider_name") val providerName: String = "",
    val tries: Int = 1,
    val ms: Long = 0,
    val text: String = "",
)

/** The same failure repeated, as one row: the newest [event] and how many times ([times]) it happened. */
data class LiveEventGroup(val event: LiveEvent, val times: Int)

@Serializable
data class LiveLoops(
    val now: Boolean = false,
    @SerialName("window_min") val windowMin: Int = 15,
    val chats: List<LiveLoopChat> = emptyList(),
)

/** A Hermes chat Magpie caught looping lately: replies stopped ([loops]) and caught and asked again ([caught]). */
@Serializable
data class LiveLoopChat(
    val chat: String = "",
    val title: String = "",
    val loops: Int = 0,
    val caught: Int = 0,
    val last: String? = null,
    val model: String = "",
    val text: String = "",
)

/** A Hermes chat that sent a request in the last ten minutes. [state]: `working`, `tool`, `between`, `idle`. */
@Serializable
data class LiveChat(
    val chat: String = "",
    val title: String = "",
    val requests: Int = 0,
    @SerialName("in_flight") val inFlight: Int = 0,
    val last: String? = null,
    val state: String = "idle",
    val looping: Boolean = false,
    @SerialName("avg_tps") val avgTps: Double? = null,
)

/** One reading of the rolling chart: when ([at], epoch ms) and how many were in flight for Hermes and the gateway. */
data class LiveSample(val at: Long, val hermes: Int, val gateway: Int, val waiting: Int)

/** What needs a look on the Live tab, worst first. */
enum class LiveProblemKind { Loop, Limit, Queue, Slow, Errors, LoopsEarlier, Retries, Canceled }

/** A problem: its [kind], how bad ([bad] or a warning, or neither for a note) and its [count]. */
data class LiveProblem(val kind: LiveProblemKind, val bad: Boolean, val warn: Boolean, val count: Long = 0)

/** A request with no first word after this long is flagged “slow start”. */
const val LIVE_LONG_WAIT_MS = 3 * 60_000L

/** The phases in the order the timeline's legend lists them. */
val LIVE_PHASES = listOf("waiting", "thinking", "answering", "tool", "working")

/** How many of [items] are in each phase, in [LIVE_PHASES] order, unknown phases as `working`. */
fun livePhaseCounts(items: List<LiveRequest>): List<Pair<String, Int>> {
    val counts = items.groupingBy { if (it.phase in LIVE_PHASES) it.phase else "working" }.eachCount()
    return LIVE_PHASES.mapNotNull { phase -> counts[phase]?.let { phase to it } }
}

/** The reading's in-flight timers have moved on by [driftMs] since; at most a minute counts. */
fun liveDrift(fetchedAtMs: Long?, nowMs: Long): Long = if (fetchedAtMs == null) 0 else (nowMs - fetchedAtMs).coerceIn(0, 60_000)

/** Everything on the Live tab that needs a look, worst first ([driftMs] as [liveDrift]). */
fun liveProblems(reply: LiveReply, driftMs: Long = 0): List<LiveProblem> = with(reply) {
    val out = mutableListOf<LiveProblem>()
    val me = hour.hermes
    if (loops.now) out += LiveProblem(LiveProblemKind.Loop, bad = true, warn = false, count = loops.chats.size.toLong())
    if (limit.limited) out += LiveProblem(LiveProblemKind.Limit, bad = true, warn = false)
    val waiting = gateway.waiting ?: 0
    if (waiting > 0) out += LiveProblem(LiveProblemKind.Queue, bad = false, warn = true, count = waiting.toLong())
    val slow = hermes.inflight.count { it.phase == "thinking" && it.elapsedMs + driftMs > LIVE_LONG_WAIT_MS }
    if (slow > 0) out += LiveProblem(LiveProblemKind.Slow, bad = false, warn = true, count = slow.toLong())
    if (me.errors > 0) out += LiveProblem(LiveProblemKind.Errors, bad = true, warn = false, count = me.errors)
    if (me.loops > 0 && !loops.now) out += LiveProblem(LiveProblemKind.LoopsEarlier, bad = false, warn = true, count = me.loops)
    val tries = me.retried + me.handedOn
    if (tries > 0) out += LiveProblem(LiveProblemKind.Retries, bad = false, warn = true, count = tries)
    if (me.canceled > 0) out += LiveProblem(LiveProblemKind.Canceled, bad = false, warn = false, count = me.canceled)
    out
}

/** The first slow-starting request's model, for the problem's sentence. */
fun liveSlowModel(reply: LiveReply, driftMs: Long = 0): String =
    reply.hermes.inflight.firstOrNull { it.phase == "thinking" && it.elapsedMs + driftMs > LIVE_LONG_WAIT_MS }?.model.orEmpty()

/** The same failure repeated (kind, model, account, message, status) as one group with a count; newest first. */
fun liveGroupEvents(events: List<LiveEvent>): List<LiveEventGroup> {
    val groups = LinkedHashMap<String, LiveEventGroup>()
    for (e in events) {
        val key = listOf(e.kind, e.model, e.providerName, e.text, e.status?.toString().orEmpty()).joinToString("|")
        val group = groups[key]
        groups[key] = if (group == null) LiveEventGroup(e, 1) else group.copy(times = group.times + 1)
    }
    return groups.values.toList()
}

/**
 * The readings kept while the Live tab is open, with a new reply's [fresh] ones merged in: one per 1.5 s at most,
 * oldest first, the ten minutes up to the newest.
 */
fun liveMergeReadings(kept: List<LiveSample>, fresh: List<LiveSample>): List<LiveSample> {
    val out = kept.toMutableList()
    for (s in fresh) if (out.none { kotlin.math.abs(it.at - s.at) < 1500 }) out += s
    out.sortBy { it.at }
    val newest = out.lastOrNull()?.at ?: return out
    return out.filter { it.at >= newest - LIVE_ROLL_MS }
}

/** The rolling chart's span: ten minutes. */
const val LIVE_ROLL_MS = 10 * 60_000L

/**
 * [samples] in [slots] equal slots over the ten minutes up to [endMs]: each slot's highest Hermes and gateway count,
 * null where no reading fell.
 */
fun liveRollingSlots(samples: List<LiveSample>, endMs: Long, slots: Int = 30): List<Pair<Int, Int>?> {
    val slot = LIVE_ROLL_MS / slots
    val start = endMs - LIVE_ROLL_MS
    val out = MutableList<Pair<Int, Int>?>(slots) { null }
    for (s in samples) {
        val i = ((s.at - start) / slot).toInt().let { if (s.at == endMs) slots - 1 else it }
        if (i !in 0 until slots) continue
        val prev = out[i]
        out[i] = if (prev == null) s.hermes to s.gateway else max(prev.first, s.hermes) to max(prev.second, s.gateway)
    }
    return out
}

/** The timeline's scale: the first of these spans (ms) that fits the longest request with a little room. */
fun liveTimelineScale(longestMs: Long): Long {
    val scales = listOf(40, 60, 120, 240, 360, 480, 720, 1200, 1800, 2400, 3600, 7200).map { it * 1000L }
    val need = max(longestMs, 10_000L) * 1.08
    return scales.firstOrNull { it >= need } ?: scales.last()
}

// ── /health ──────────────────────────────────────────────────────────────────────────────────

/** `/health?days=1|7|30`: problems for Hermes and the whole gateway, and the apps with the most. */
@Serializable
data class LiveHealthReply(
    val schema: Int = 0,
    @SerialName("fetched_at") val fetchedAt: String? = null,
    val configured: Boolean? = null,
    val days: Int = 7,
    val hermes: LiveHealthBlock? = null,
    val gateway: LiveHealthBlock? = null,
    val apps: List<LiveHealthApp> = emptyList(),
)

/** One side's problems: counts, their shares of [calls] (null with no calls) and the per-day (or hour) [series]. */
@Serializable
data class LiveHealthBlock(
    val calls: Long = 0,
    val errors: Long = 0,
    val retried: Long = 0,
    val canceled: Long = 0,
    val loops: Long = 0,
    @SerialName("error_rate") val errorRate: Double? = null,
    @SerialName("retry_rate") val retryRate: Double? = null,
    @SerialName("cancel_rate") val cancelRate: Double? = null,
    @SerialName("loop_rate") val loopRate: Double? = null,
    val series: List<LiveHealthPoint> = emptyList(),
) {
    /** Nothing failed, needed another try, was cancelled or looped. */
    val healthy: Boolean get() = errors == 0L && retried == 0L && canceled == 0L && loops == 0L

    /** The count of a [LiveHealthKind]. */
    fun count(kind: LiveHealthKind): Long = when (kind) {
        LiveHealthKind.Errors -> errors
        LiveHealthKind.Retried -> retried
        LiveHealthKind.Canceled -> canceled
        LiveHealthKind.Loops -> loops
    }

    /** The share of calls of a [LiveHealthKind], worked out when the reply leaves it out. */
    fun rate(kind: LiveHealthKind): Double? = when (kind) {
        LiveHealthKind.Errors -> errorRate
        LiveHealthKind.Retried -> retryRate
        LiveHealthKind.Canceled -> cancelRate
        LiveHealthKind.Loops -> loopRate
    } ?: if (calls > 0) count(kind).toDouble() / calls else null
}

/** The four problems the health section counts, in its order. */
enum class LiveHealthKind { Errors, Retried, Canceled, Loops }

@Serializable
data class LiveHealthPoint(
    val time: String? = null,
    val label: String = "",
    val calls: Long = 0,
    val errors: Long = 0,
    val retried: Long = 0,
    val canceled: Long = 0,
    val loops: Long = 0,
) {
    val problems: Long get() = errors + retried + canceled + loops
}

/** An app on the gateway with problems in the period; [hermes] when it's Hermes. */
@Serializable
data class LiveHealthApp(
    val id: String = "",
    val name: String = "",
    val calls: Long = 0,
    val errors: Long = 0,
    val retried: Long = 0,
    val canceled: Long = 0,
    val loops: Long = 0,
    val hermes: Boolean = false,
)
