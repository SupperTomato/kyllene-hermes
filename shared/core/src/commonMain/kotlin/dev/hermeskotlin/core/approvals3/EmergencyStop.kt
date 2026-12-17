package dev.hermeskotlin.core.approvals3

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/**
 * How far the emergency stop reaches; each level includes the ones before it. Not a chat's Stop: this one control is
 * for all agent work at once, from anywhere in the app (and the quick-settings tile).
 */
@Serializable
enum class EmergencyStopLevel {
    /** Nothing held. */
    Off,

    /** Phone actions: every phone tool and screen control the agent asks for is refused, and those running stop. */
    PhoneActions,

    /** Everything: phone actions, plus every running turn on the gateway interrupted and every scheduled job paused. */
    Everything,
}

/** A routine the emergency stop paused, so Resume starts only those again. */
@Serializable
data class EmergencyStopPausedJob(val gateway: String, val profile: String?, val id: String, val name: String = "")

/** One line of the stop's log: engaged, raised, resumed, with what it did. */
@Serializable
data class EmergencyStopEvent(val at: Long, val action: EmergencyStopAction, val level: EmergencyStopLevel, val detail: String = "")

@Serializable
enum class EmergencyStopAction { Engaged, Raised, Resumed, GatewayRetried }

/** What's held now; kept on the device, so it survives a restart until the user resumes. */
@Serializable
data class EmergencyStopState(
    val level: EmergencyStopLevel = EmergencyStopLevel.Off,
    val since: Long = 0,
    val pausedJobs: List<EmergencyStopPausedJob> = emptyList(),
    val log: List<EmergencyStopEvent> = emptyList(),
    /** The last engage's or resume's outcome, for the page to show. */
    val lastReport: EmergencyStopReport? = null,
) {
    val engaged: Boolean get() = level != EmergencyStopLevel.Off
}

/**
 * What one engage, raise or resume did: phone actions stopped here at once, then what the gateway did, and what it
 * couldn't reach (the gateway offline, a turn or a routine that refused).
 */
@Serializable
data class EmergencyStopReport(
    val phoneActionsStopped: Int = 0,
    val turnsInterrupted: Int = 0,
    val jobsPaused: Int = 0,
    val jobsResumed: Int = 0,
    /** The gateway couldn't be reached at all: its part is still to do. */
    val gatewayUnreached: Boolean = false,
    /** Turns or routines it reached but couldn't stop, by name or id. */
    val failures: List<String> = emptyList(),
)

/** This device's own part: phone actions running or ringing now. Returns how many it stopped. */
fun interface EmergencyStopLocal {
    suspend fun stopAll(): Int
}

/** The gateway's part, through its own calls (`session.interrupt`, the cron pause and resume routes). */
interface EmergencyStopGateway {
    /** False while not connected to a gateway: nothing else is tried then. */
    fun reachable(): Boolean

    /** Interrupts every running turn the gateway lists: how many it did, and what refused. */
    suspend fun interruptRunning(): Pair<Int, List<String>>

    /** Pauses every scheduled, enabled job: those it paused, and what refused. */
    suspend fun pauseJobs(): Pair<List<EmergencyStopPausedJob>, List<String>>

    /** Resumes [jobs]: how many it did, and what refused. */
    suspend fun resumeJobs(jobs: List<EmergencyStopPausedJob>): Pair<Int, List<String>>
}

/**
 * The emergency stop: one control that halts agent work. Offline first: engaging writes the state at once (so the phone
 * tools refuse from that moment, and still after a restart), stops this device's phone actions, and only then tells
 * the gateway, within [gatewayBudgetMs]. What it stopped and what it couldn't reach is kept in [state]'s report. Only
 * [resume] lets work go again, and it starts only the routines the stop itself paused. Every step goes in the log.
 */
class EmergencyStop(
    private val store: KeyValueStore,
    private val local: () -> List<EmergencyStopLocal>,
    private val gateway: () -> EmergencyStopGateway?,
    private val now: () -> Long = { getTimeMillis() },
    private val gatewayBudgetMs: Long = 15_000,
) {
    private val _state = MutableStateFlow(EmergencyStopState())
    val state: StateFlow<EmergencyStopState> = _state.asStateFlow()
    private val lock = Mutex()
    private var loaded = false

    /** Phone actions are refused: read on every phone tool call, so it doesn't suspend. */
    val blocksPhoneActions: Boolean get() = _state.value.engaged

    suspend fun load() = lock.withLock { loadLocked() }

    private suspend fun loadLocked() {
        if (loaded) return
        loaded = true
        val saved = runCatching { store.get(KEY)?.let { HermesJson.decodeFromString<EmergencyStopState>(it) } }.getOrNull()
        if (saved != null) _state.value = saved
    }

    /**
     * Engages the stop at [level] (at least [EmergencyStopLevel.PhoneActions]), or raises it there; a lower level than
     * the one held changes nothing, as only [resume] lowers it.
     */
    suspend fun engage(level: EmergencyStopLevel = EmergencyStopLevel.Everything): EmergencyStopReport = lock.withLock {
        loadLocked()
        val wanted = maxOf(level, EmergencyStopLevel.PhoneActions)
        val before = _state.value
        val raised = wanted > before.level
        val target = if (raised) wanted else before.level
        // Written first, before anything that could fail or wait: from here on phone actions are refused.
        val action = if (before.engaged) EmergencyStopAction.Raised else EmergencyStopAction.Engaged
        save(before.copy(level = target, since = if (before.engaged) before.since else now()))
        val stoppedHere = local().sumOf { part -> runCatching { part.stopAll() }.getOrDefault(0) }
        var report = EmergencyStopReport(phoneActionsStopped = stoppedHere)
        var paused = emptyList<EmergencyStopPausedJob>()
        if (target == EmergencyStopLevel.Everything) {
            val part = gatewayPart()
            paused = part.second
            report = report.copy(
                turnsInterrupted = part.first.turnsInterrupted,
                jobsPaused = part.first.jobsPaused,
                gatewayUnreached = part.first.gatewayUnreached,
                failures = part.first.failures,
            )
        }
        val after = _state.value
        save(
            after.copy(
                pausedJobs = (after.pausedJobs + paused).distinct(),
                log = (after.log + EmergencyStopEvent(now(), if (raised || !before.engaged) action else EmergencyStopAction.GatewayRetried, target, describe(report))).takeLast(MAX_LOG),
                lastReport = report,
            ),
        )
        report
    }

    /** Lifts the stop: phone actions are allowed again, and the routines the stop paused start again. */
    suspend fun resume(): EmergencyStopReport = lock.withLock {
        loadLocked()
        val before = _state.value
        if (!before.engaged) return@withLock EmergencyStopReport()
        var report = EmergencyStopReport()
        var stillPaused = before.pausedJobs
        if (before.pausedJobs.isNotEmpty()) {
            val ops = gateway()
            if (ops == null || !ops.reachable()) {
                report = report.copy(gatewayUnreached = true)
            } else {
                val (resumed, failed) = withTimeoutOrNull(gatewayBudgetMs) { safely(0) { ops.resumeJobs(before.pausedJobs) } }
                    ?: (0 to listOf(TIMED_OUT))
                report = report.copy(jobsResumed = resumed, failures = failed)
                if (failed.isEmpty()) stillPaused = emptyList()
            }
        }
        save(
            before.copy(
                level = EmergencyStopLevel.Off,
                since = 0,
                // Paused jobs it couldn't resume stay listed, so the page says which to start by hand.
                pausedJobs = stillPaused,
                log = (before.log + EmergencyStopEvent(now(), EmergencyStopAction.Resumed, EmergencyStopLevel.Off, describe(report))).takeLast(MAX_LOG),
                lastReport = report,
            ),
        )
        report
    }

    /** The gateway's part: what it did, and the jobs it paused (for Resume). */
    private suspend fun gatewayPart(): Pair<EmergencyStopReport, List<EmergencyStopPausedJob>> {
        val ops = gateway()
        if (ops == null || !ops.reachable()) return EmergencyStopReport(gatewayUnreached = true) to emptyList()
        return withTimeoutOrNull(gatewayBudgetMs) {
            val (turns, turnFailures) = safely(0) { ops.interruptRunning() }
            val (paused, jobFailures) = safely(emptyList<EmergencyStopPausedJob>()) { ops.pauseJobs() }
            EmergencyStopReport(turnsInterrupted = turns, jobsPaused = paused.size, failures = turnFailures + jobFailures) to paused
        } ?: (EmergencyStopReport(gatewayUnreached = true, failures = listOf(TIMED_OUT)) to emptyList())
    }

    private suspend fun save(state: EmergencyStopState) {
        _state.value = state
        runCatching { store.put(KEY, HermesJson.encodeToString(EmergencyStopState.serializer(), state)) }
    }

    private suspend fun <T> safely(fallback: T, block: suspend () -> Pair<T, List<String>>): Pair<T, List<String>> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        fallback to listOf(e.message ?: e::class.simpleName ?: "error")
    }

    companion object {
        const val KEY = "approvals3.emergencyStop.v1"
        const val MAX_LOG = 50
        const val TIMED_OUT = "timed out"

        /** What the agent hears when a phone action is refused while the stop is on. */
        const val REFUSAL = "The user pressed the emergency stop on the phone: phone actions are refused until they resume it."

        /** One plain line for the log, in English (the page shows the numbers in the app's language). */
        fun describe(report: EmergencyStopReport): String = buildList {
            if (report.phoneActionsStopped > 0) add("${report.phoneActionsStopped} phone action(s) stopped")
            if (report.turnsInterrupted > 0) add("${report.turnsInterrupted} turn(s) interrupted")
            if (report.jobsPaused > 0) add("${report.jobsPaused} routine(s) paused")
            if (report.jobsResumed > 0) add("${report.jobsResumed} routine(s) resumed")
            if (report.gatewayUnreached) add("gateway not reached")
            if (report.failures.isNotEmpty()) add("failed: ${report.failures.joinToString()}")
        }.joinToString("; ")
    }
}
