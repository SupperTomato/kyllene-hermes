package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.sessions.ActiveSessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn

/**
 * What a chat has going on beside its turn: background processes the agent started and subagents still at work.
 * Kept apart from [ChatState.running], which says only that a reply is being written: a dev server can outlive any
 * number of turns without the agent being busy.
 */
data class BackgroundWork(val processes: Int = 0, val subagents: Int = 0) {
    val any: Boolean get() = processes > 0 || subagents > 0
    val total: Int get() = processes + subagents
}

/**
 * The background work of a chat, from its latest `process.list` ([processes], null when not known yet) and the
 * [subagents] it has seen. Only subagents queued or running count: one sent off unwatched has no known end here,
 * and counting it would leave a badge on forever.
 */
fun backgroundWorkOf(processes: List<BackgroundProcess>?, subagents: List<Subagent>): BackgroundWork =
    BackgroundWork(
        processes = processes.orEmpty().count { it.running },
        subagents = subagents.count { it.status.live },
    )

/**
 * The chat's [BackgroundWork] as it changes: `process.list` every [pollMillis] while [asking] says so (in sight),
 * its subagents as they are seen. A failed read keeps the last answer rather than blinking off.
 */
fun ChatSession.backgroundWorkFlow(pollMillis: Long = BACKGROUND_POLL_MS, asking: () -> Boolean = { true }): Flow<BackgroundWork> {
    val polled = flow<List<BackgroundProcess>?> {
        emit(null)
        while (true) {
            // Each answer is emitted, the same one too: it says the chat was seen just now.
            if (asking()) processes()?.let { emit(it) }
            delay(pollMillis)
        }
    }
    return combine(polled, state.map { it.subagents }.distinctUntilChanged()) { list, agents -> backgroundWorkOf(list, agents) }
}

/**
 * The background work of each chat this device has had open, by stored session id, as last seen. Only the open
 * chat is asked (`process.list` needs its runtime session), so another chat's entry is the one it had on leaving,
 * and goes after [BACKGROUND_MAX_AGE_MS] unseen rather than claim a process still runs. Nothing while [enabled]
 * is off (Settings › Background work), and nothing is asked while the app is out of sight.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun trackBackgroundWork(
    host: ChatHost,
    active: ActiveSessions,
    enabled: Flow<Boolean>,
    scope: CoroutineScope,
    clock: () -> Long,
): StateFlow<Map<String, BackgroundWork>> {
    val seen = enabled.distinctUntilChanged().flatMapLatest { on ->
        if (!on) return@flatMapLatest flowOf(emptyMap())
        host.session.flatMapLatest { chat ->
            if (chat == null) emptyFlow() else {
                combine(chat.state.map { it.storedSessionId }.distinctUntilChanged(), chat.backgroundWorkFlow(asking = { !active.inBackground })) { id, work -> id to work }
            }
        }.scan(emptyMap<String, Pair<BackgroundWork, Long>>()) { all, (id, work) ->
            when {
                id == null -> all
                work.any -> all + (id to (work to clock()))
                else -> all - id
            }
        }.map { it }
    }
    // Looked at again now and then, so an entry left behind expires though nothing else changes.
    val ticks = flow {
        while (true) {
            emit(Unit)
            delay(BACKGROUND_EXPIRY_CHECK_MS)
        }
    }
    return combine(seen, ticks) { all, _ ->
        val now = clock()
        all.filterValues { (_, at) -> now - at < BACKGROUND_MAX_AGE_MS }.mapValues { it.value.first }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyMap())
}

/** How often the open chat is asked for its background processes. */
const val BACKGROUND_POLL_MS = 5_000L

/** A chat not seen for this long stops showing the background work it had. */
const val BACKGROUND_MAX_AGE_MS = 10 * 60_000L

private const val BACKGROUND_EXPIRY_CHECK_MS = 60_000L
