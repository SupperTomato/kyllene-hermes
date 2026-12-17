package dev.hermeskotlin.core.roomsbots

import dev.hermeskotlin.core.chats3.ProfiledChat

/** Where one agent stands on the fleet board. */
enum class FleetState { NeedsYou, Running, Completed, Idle }

/**
 * One card of the fleet board: a chat of any profile, its state, the question it waits on (when it does), its
 * subagents still at work, and for a finished one how faded it is (1 just finished, toward 0 at [FLEET_COMPLETED_MS]).
 */
data class FleetCard(
    val chat: ProfiledChat,
    val state: FleetState,
    /** What it waits on the user for ("Needs approval"…), when it does. */
    val waitingOn: String? = null,
    val subagents: Int = 0,
    val fade: Float = 1f,
)

/** What the board knows of one chat besides its row: from the app's live statuses and attention, never polled for. */
data class FleetLive(val running: Boolean = false, val waitingOn: String? = null, val subagents: Int = 0)

/**
 * The fleet board: every profile's chats that are doing something, waiting, or finished in the last half hour, in
 * that order, plus up to [idleShown] recent idle ones. [live] is keyed by session id; [nowSeconds] is epoch seconds.
 * After hermes-native-gui's Fleet Mission Control (running, blocked, idle, completed fading after 30 min).
 */
fun fleetBoard(chats: List<ProfiledChat>, live: Map<String, FleetLive>, nowSeconds: Double, idleShown: Int = FLEET_IDLE_SHOWN): List<FleetCard> {
    val cards = chats.distinctBy { it.key }.map { chat ->
        val status = live[chat.session.id] ?: FleetLive()
        val age = chat.session.activityAt?.let { nowSeconds - it }
        val state = when {
            status.waitingOn != null -> FleetState.NeedsYou
            status.running || status.subagents > 0 -> FleetState.Running
            age != null && age >= 0 && age * 1000 < FLEET_COMPLETED_MS -> FleetState.Completed
            else -> FleetState.Idle
        }
        val fade = if (state == FleetState.Completed && age != null) (1f - (age * 1000 / FLEET_COMPLETED_MS).toFloat()).coerceIn(0.35f, 1f) else 1f
        FleetCard(chat, state, status.waitingOn, status.subagents, fade)
    }
    val busy = cards.filter { it.state != FleetState.Idle }
        .sortedWith(compareBy<FleetCard> { it.state.ordinal }.thenByDescending { it.chat.session.activityAt ?: 0.0 })
    val idle = cards.filter { it.state == FleetState.Idle }.sortedByDescending { it.chat.session.activityAt ?: 0.0 }.take(idleShown)
    return busy + idle
}

/** How many of each state the board holds, for its header. */
fun fleetCounts(cards: List<FleetCard>): Map<FleetState, Int> = FleetState.entries.associateWith { state -> cards.count { it.state == state } }

/** A finished agent stays on the board this long, fading. */
const val FLEET_COMPLETED_MS = 30 * 60_000L

/** Idle chats the board shows under the busy ones. */
const val FLEET_IDLE_SHOWN = 12

/** How often the board reads the chat list again while it is on screen. */
const val FLEET_REFRESH_MS = 30_000L
