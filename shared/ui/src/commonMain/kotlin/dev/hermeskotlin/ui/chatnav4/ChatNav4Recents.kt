package dev.hermeskotlin.ui.chatnav4

import androidx.compose.ui.geometry.Offset
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.ui.sessions.RowStatus
import kotlin.math.abs

/*
 * The recents switcher (chatnav4, R4-2-4): from a chat, two fingers swiped sideways move to the next or previous
 * recent chat, and a two-finger pinch shows the recent chats as cards to tap into. After Wing's recent-conversation
 * gestures and switcher (tarkilhk/Wing @b732b75, MIT), written afresh for Compose on Luna's chat list.
 */

/** Why a chat is among the recents, most pressing first. */
enum class RecentKind { Waiting, Running, Unread, Recent }

/** A chat the switcher offers, and why. */
data class RecentCard(val session: SessionSummary, val kind: RecentKind)

/** What [status] makes of a chat for the switcher. */
internal fun recentKindOf(status: RowStatus?): RecentKind = when {
    status?.waiting != null -> RecentKind.Waiting
    status?.running == true -> RecentKind.Running
    status?.newReply == true -> RecentKind.Unread
    else -> RecentKind.Recent
}

/**
 * The recents: the chats waiting on the user, then those running, then those with a reply not yet read, then the rest
 * by latest activity, at most [limit]. Archived chats are left out. The open chat ([openId]) is kept, in its place, so
 * a swipe knows where it is.
 */
fun chatNav4Recents(sessions: List<SessionSummary>, statuses: Map<String, RowStatus>, openId: String?, limit: Int = 12): List<RecentCard> {
    val cards = sessions
        .filter { !it.archived }
        .distinctBy { it.id }
        .map { RecentCard(it, recentKindOf(statuses[it.id])) }
        .sortedWith(
            compareBy<RecentCard> { it.kind.ordinal }
                .thenByDescending { it.session.activityAt ?: Double.NEGATIVE_INFINITY }
                .thenBy { it.session.id },
        )
    val kept = cards.take(limit)
    if (openId == null || kept.any { it.session.id == openId }) return kept
    // The open chat fell past the limit: it replaces the last, so a swipe from it still goes somewhere.
    val open = cards.firstOrNull { it.session.id == openId } ?: return kept
    return (kept.dropLast(1) + open).sortedWith(compareBy<RecentCard> { it.kind.ordinal }.thenByDescending { it.session.activityAt ?: Double.NEGATIVE_INFINITY })
}

/**
 * The chat a swipe moves to from [openId]: the next card ([forward]) or the one before. From a chat not among them
 * (a new chat), forward is the first card. Null at either end: a swipe there does nothing.
 */
fun chatNav4Neighbour(recents: List<RecentCard>, openId: String?, forward: Boolean): SessionSummary? {
    val at = recents.indexOfFirst { it.session.id == openId }
    if (at < 0) return if (forward) recents.firstOrNull()?.session else null
    return recents.getOrNull(if (forward) at + 1 else at - 1)?.session
}

/** What two fingers did on the chat. */
sealed interface TwoFingerGesture {
    /** Both moved sideways together; [forward] when they went toward the start (left in a left-to-right layout). */
    data class Swipe(val forward: Boolean) : TwoFingerGesture

    /** They came together: show the recents. */
    data object Pinch : TwoFingerGesture
}

/**
 * Tells a two-finger sideways swipe or pinch from everything else, from the pointers down at each step. Only two
 * fingers that land close in time count: one finger already moving (scrolling, a wide table or a code block slid
 * sideways) never turns into a gesture, nor does anything a view under the fingers took for itself ([othersConsumed]):
 * then nothing fires until every finger is up. Fires at most once per touch.
 */
class TwoFingerTracker(
    /** How far both fingers travel sideways before it's a swipe, in px. */
    private val swipePx: Float,
    /** A pinch is the fingers' distance shrinking to this share of where it started. */
    private val pinchRatio: Float = 0.65f,
    /** A finger moving further than this, alone, before the second lands, rules the touch out, in px. */
    private val slopPx: Float = swipePx / 4,
) {
    private var starts: Map<Long, Offset> = emptyMap()
    private var firstDown: Offset? = null
    private var ruledOut = false
    private var fired = false

    /**
     * The fingers down now, by pointer id, and whether a view under them used this movement. Returns the gesture the
     * first time one is made out, else null.
     */
    fun update(down: Map<Long, Offset>, othersConsumed: Boolean, rtl: Boolean = false): TwoFingerGesture? {
        if (down.isEmpty()) {
            reset()
            return null
        }
        if (othersConsumed) ruledOut = true
        if (ruledOut || fired) return null
        if (down.size > 2) {
            ruledOut = true
            return null
        }
        if (down.size == 1) {
            val only = down.values.first()
            val first = firstDown
            if (first == null) firstDown = only else if ((only - first).getDistance() > slopPx) ruledOut = true
            // A second finger lifted first: the touch is over for the switcher.
            if (starts.isNotEmpty()) ruledOut = true
            return null
        }
        if (starts.isEmpty() || starts.keys != down.keys) {
            if (starts.isNotEmpty()) {
                ruledOut = true
                return null
            }
            starts = down
            return null
        }
        val ids = down.keys.toList()
        val a0 = starts.getValue(ids[0])
        val b0 = starts.getValue(ids[1])
        val a = down.getValue(ids[0])
        val b = down.getValue(ids[1])
        val da = a - a0
        val db = b - b0
        val startGap = (a0 - b0).getDistance()
        val gap = (a - b).getDistance()
        if (startGap > 0f && gap / startGap < pinchRatio) {
            fired = true
            return TwoFingerGesture.Pinch
        }
        val sameWay = da.x * db.x > 0
        val sideways = abs(da.x) > 2 * abs(da.y) && abs(db.x) > 2 * abs(db.y)
        if (sameWay && sideways && abs(da.x) >= swipePx && abs(db.x) >= swipePx) {
            fired = true
            val leftward = da.x < 0
            return TwoFingerGesture.Swipe(forward = leftward != rtl)
        }
        // Moving up or down together is the list scrolling: not a swipe.
        if (abs(da.y) > swipePx && abs(db.y) > swipePx) ruledOut = true
        return null
    }

    private fun reset() {
        starts = emptyMap()
        firstDown = null
        ruledOut = false
        fired = false
    }
}
