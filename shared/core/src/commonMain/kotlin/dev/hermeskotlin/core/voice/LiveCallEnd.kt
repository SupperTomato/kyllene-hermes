package dev.hermeskotlin.core.voice

/*
 * The end of a live call: why it ended, how long it ran and about what it cost, and the cap that ends a call left
 * running. After Hermes Live (MIT, mattstyles333/hermes-live @2c5f4ef: CallLimits, CallSummary, EndReason): the cost is
 * the vendor's billed voice seconds when the session's close says them, else the call's length, at a per-minute price.
 */

/** Why a live call ended, for its summary. */
enum class LiveCallEndReason {
    /** Hung up here: End, the notification, a headset, typing. */
    You,
    /** "Stop" or goodbye said in the call. */
    Goodbye,
    /** The silence hang-up (after the still-there check, when that's on). */
    Idle,
    /** The call-length cap. */
    Cap,
    /** The connection dropped and couldn't be dialled again. */
    Dropped,
    /** The voice side ended it, or it failed. */
    Ended,
}

/** One finished live call: [durationMs] from the voice being up to the end; [voiceSeconds] as the vendor billed them. */
data class LiveCallSummary(
    val durationMs: Long,
    val engine: String,
    val reason: LiveCallEndReason,
    val usdPerMinute: Double,
    val voiceSeconds: Double? = null,
    /** Time on standby, with the paid connection closed: not billed. */
    val standbyMs: Long = 0,
) {
    /** The estimate: billed seconds when known, else the call's length off standby, at [usdPerMinute]. */
    val costUsd: Double get() =
        ((voiceSeconds?.takeIf { it >= 0 } ?: ((durationMs - standbyMs).coerceAtLeast(0) / 1000.0)) / 60.0) * usdPerMinute
}

/** Short sounds a live call plays on the device. */
enum class LiveCallSound { LinkDown, LinkBack, TaskStarted, TaskResult }

/**
 * About what a minute of [engine] costs on an API key, in US dollars: Hermes Live's estimates (GPT-Live 0.05, Grok
 * Voice 0.08). A plan's calls cost nothing extra; Settings › Voice can set the price.
 */
fun liveEngineUsdPerMinute(engine: String): Double = when (engine) {
    "grok-live" -> 0.08
    else -> 0.05
}

/** "4:12" or "1:02:03". */
fun liveCallClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
}

/**
 * The call-length cap on a monotonic clock [now]: [tick] says, once each, when to warn ([warnMs] before) and when to
 * hang up. [capMs] 0 or less never does.
 */
class LiveCallCap(private val capMs: Long, private val now: () -> Long, private val warnMs: Long = LIVE_CALL_CAP_WARN_MS) {
    enum class Step { None, Warn, HangUp }

    private var startedAt: Long? = null
    private var warned = false
    private var ended = false

    /** The voice is up: the cap counts from here (once). */
    fun start() {
        if (startedAt == null) startedAt = now()
    }

    fun tick(): Step {
        val from = startedAt ?: return Step.None
        if (capMs <= 0 || ended) return Step.None
        val ran = now() - from
        if (ran >= capMs) {
            ended = true
            return Step.HangUp
        }
        if (!warned && warnMs in 1 until capMs && ran >= capMs - warnMs) {
            warned = true
            return Step.Warn
        }
        return Step.None
    }
}

const val LIVE_CALL_CAP_WARN_MS = 60_000L

/** What the voice is told a minute before the cap; for the model, so in English (as Hermes Live's CAP_WARNING). */
const val LIVE_CALL_CAP_WARNING = "Tell the user, in a few words, that this call ends in one minute because of its time limit."

/** What the voice is told when a quiet call checks in (hermsy's callCheckIn). */
const val LIVE_CALL_STILL_THERE = "The line has been quiet for a while. Ask the user, in a few words, whether they're still there."

/** What the voice is told before a quiet call hangs up after its check-in (hermsy's callQuietGoodbye). */
const val LIVE_CALL_QUIET_GOODBYE = "Nobody answered. Say a short goodbye, for example that you'll hang up for now and they can call any time."
