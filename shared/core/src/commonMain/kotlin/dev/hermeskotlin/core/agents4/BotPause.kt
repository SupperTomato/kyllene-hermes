package dev.hermeskotlin.core.agents4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One routine a bot pause switched off (or is about to), so Resume switches back on exactly those. */
@Serializable
data class BotPausedRoutine(val id: String, val profile: String? = null, val name: String = "")

/** A turn of the bot's that is running now: what Pause stops. */
data class BotRunningTurn(val ids: List<String>, val title: String)

/**
 * One paused bot, kept on the device. [pending] holds the routines still to switch off: it is written before the
 * first one is, so a pause cut short (the app closed half-way) is finished the next time the bot's menu is read,
 * as usual-bot's pauses.ts does. [routines] are those switched off so far.
 */
@Serializable
data class BotPauseRecord(
    val gateway: String,
    val bot: String,
    val at: Long = 0,
    val routines: List<BotPausedRoutine> = emptyList(),
    val pending: List<BotPausedRoutine> = emptyList(),
) {
    val key: String get() = botPauseKey(gateway, bot)
}

/** What Pause would do now, for the question before it: the turns it stops and the routines it switches off. */
data class BotPausePlan(val turns: List<BotRunningTurn>, val routines: List<BotPausedRoutine>, val unreachable: Boolean = false)

/** What a pause or resume did, and what it couldn't (by name). */
data class BotPauseReport(
    val turnsStopped: Int = 0,
    val routinesPaused: Int = 0,
    val routinesResumed: Int = 0,
    val failed: List<String> = emptyList(),
    val unreachable: Boolean = false,
)

/** The gateway calls a bot pause is made of; the app has no single pause call to make (canonical.py declares none). */
interface BotPauseGateway {
    /** The gateway in use, as text (GatewayUrl.value); null while not connected. */
    fun gateway(): String?

    /** The bot's turns running now: those of its profile, or of the chats known by [chatIds]. */
    suspend fun runningTurns(bot: String, chatIds: Set<String>): List<BotRunningTurn>

    /** Stops one turn, through the same interrupt the chat's Stop uses. */
    suspend fun stop(turn: BotRunningTurn): Boolean

    /** The bot's routines that are switched on now; null when they couldn't be read. */
    suspend fun enabledRoutines(bot: String): List<BotPausedRoutine>?

    /** Every routine id of the bot that is paused now (to skip resuming one already on); null when unreadable. */
    suspend fun pausedRoutineIds(bot: String): Set<String>?

    suspend fun pauseRoutine(routine: BotPausedRoutine): Boolean

    suspend fun resumeRoutine(routine: BotPausedRoutine): Boolean
}

internal fun botPauseKey(gateway: String, bot: String) = "$gateway|${bot.lowercase()}"

/**
 * Pause one bot, built from parts because Hermes's own /pause holds the whole gateway: its running turns stop, its
 * routines are switched off, and the ones that were on are remembered here, on the device, so Resume puts back exactly
 * those (a routine the user had paused before stays paused). Nothing runs on its own: every call comes from a tap.
 * After usual-bot's per-bot pauses (Apache-2.0).
 */
class BotPause(
    private val store: KeyValueStore,
    private val ops: () -> BotPauseGateway?,
    private val now: () -> Long = { getTimeMillis() },
) {
    private val _paused = MutableStateFlow<Map<String, BotPauseRecord>>(emptyMap())

    /** The paused bots, by [BotPauseRecord.key]. */
    val paused: StateFlow<Map<String, BotPauseRecord>> = _paused.asStateFlow()
    private val lock = Mutex()
    private var loaded = false

    suspend fun load() = lock.withLock { loadLocked() }

    /** The record of [bot] on the gateway in use, or null when it isn't paused there. */
    fun recordOf(bot: String): BotPauseRecord? {
        val gateway = ops()?.gateway() ?: return null
        return _paused.value[botPauseKey(gateway, bot)]
    }

    /** What pausing [bot] would stop and switch off, read now; [chatIds] are its chats' ids the app knows. */
    suspend fun plan(bot: String, chatIds: Set<String> = emptySet()): BotPausePlan {
        val gateway = ops()?.takeIf { it.gateway() != null } ?: return BotPausePlan(emptyList(), emptyList(), unreachable = true)
        val turns = safely(emptyList()) { gateway.runningTurns(bot, chatIds) }
        val routines = safely(null) { gateway.enabledRoutines(bot) }
        return BotPausePlan(turns, routines.orEmpty(), unreachable = routines == null)
    }

    /**
     * Pauses [bot]: writes the routines in [plan] as pending first, stops its running turns, then switches each routine
     * off, moving it from pending to paused as it goes. A bot paused already keeps its earlier list too.
     */
    suspend fun pause(bot: String, plan: BotPausePlan): BotPauseReport = lock.withLock {
        loadLocked()
        val gateway = ops() ?: return@withLock BotPauseReport(unreachable = true)
        val url = gateway.gateway() ?: return@withLock BotPauseReport(unreachable = true)
        val key = botPauseKey(url, bot)
        val before = _paused.value[key]
        var record = BotPauseRecord(
            gateway = url,
            bot = bot.lowercase(),
            at = before?.at ?: now(),
            routines = before?.routines.orEmpty(),
            pending = (before?.pending.orEmpty() + plan.routines).distinctBy { it.id to it.profile },
        )
        save(record)
        var stopped = 0
        val failed = mutableListOf<String>()
        for (turn in plan.turns) {
            if (safely(false) { gateway.stop(turn) }) stopped++ else failed += turn.title
        }
        val (after, paused, notPaused) = switchOff(gateway, record)
        record = after
        save(record)
        BotPauseReport(turnsStopped = stopped, routinesPaused = paused, failed = failed + notPaused)
    }

    /** Finishes a pause the app was closed in the middle of: the routines still pending are switched off. */
    suspend fun finishInterrupted(bot: String): BotPauseReport? = lock.withLock {
        loadLocked()
        val gateway = ops() ?: return@withLock null
        val url = gateway.gateway() ?: return@withLock null
        val record = _paused.value[botPauseKey(url, bot)]?.takeIf { it.pending.isNotEmpty() } ?: return@withLock null
        val (after, paused, failed) = switchOff(gateway, record)
        save(after)
        BotPauseReport(routinesPaused = paused, failed = failed)
    }

    /**
     * Resumes [bot]: switches back on the routines the pause switched off, and no others. Those it couldn't reach stay
     * listed, so a second Resume tries them again; the record goes once none are left.
     */
    suspend fun resume(bot: String): BotPauseReport = lock.withLock {
        loadLocked()
        val gateway = ops() ?: return@withLock BotPauseReport(unreachable = true)
        val url = gateway.gateway() ?: return@withLock BotPauseReport(unreachable = true)
        val key = botPauseKey(url, bot)
        val record = _paused.value[key] ?: return@withLock BotPauseReport()
        // A routine switched back on by hand in the meantime is left alone: only those still paused are resumed.
        val stillPaused = safely(null) { gateway.pausedRoutineIds(bot) }
        var resumed = 0
        val left = mutableListOf<BotPausedRoutine>()
        val failed = mutableListOf<String>()
        for (routine in record.routines + record.pending) {
            if (stillPaused != null && routine.id !in stillPaused) continue
            if (safely(false) { gateway.resumeRoutine(routine) }) {
                resumed++
            } else {
                left += routine
                failed += routine.name.ifBlank { routine.id }
            }
        }
        if (left.isEmpty()) remove(key) else save(record.copy(routines = left, pending = emptyList()))
        BotPauseReport(routinesResumed = resumed, failed = failed)
    }

    private suspend fun switchOff(gateway: BotPauseGateway, start: BotPauseRecord): Triple<BotPauseRecord, Int, List<String>> {
        var record = start
        var paused = 0
        val failed = mutableListOf<String>()
        for (routine in start.pending) {
            val ok = safely(false) { gateway.pauseRoutine(routine) }
            record = record.copy(
                pending = record.pending - routine,
                routines = if (ok) (record.routines + routine).distinctBy { it.id to it.profile } else record.routines,
            )
            save(record)
            if (ok) paused++ else failed += routine.name.ifBlank { routine.id }
        }
        return Triple(record, paused, failed)
    }

    private suspend fun loadLocked() {
        if (loaded) return
        loaded = true
        val saved = runCatching { store.get(KEY)?.let { HermesJson.decodeFromString(SERIALIZER, it) } }.getOrNull()
        if (saved != null) _paused.value = saved.associateBy { it.key }
    }

    private suspend fun save(record: BotPauseRecord) = write(_paused.value + (record.key to record))

    private suspend fun remove(key: String) = write(_paused.value - key)

    private suspend fun write(next: Map<String, BotPauseRecord>) {
        _paused.value = next
        runCatching {
            if (next.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, next.values.toList()))
        }
    }

    private suspend fun <T> safely(fallback: T, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        fallback
    }

    companion object {
        const val KEY = "agents4.bot_pauses.v1"
        private val SERIALIZER = ListSerializer(BotPauseRecord.serializer())
    }
}
