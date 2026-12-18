package dev.hermeskotlin.ui.chatnav4

import androidx.compose.ui.geometry.Offset
import dev.hermeskotlin.core.chat.Waiting
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.ui.sessions.RowStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatNav4RecentsTest {
    private fun chat(id: String, at: Double, archived: Boolean = false) = SessionSummary(id, title = "Chat $id", lastActive = at, archived = archived)

    private val rows = listOf(chat("a", 50.0), chat("b", 40.0), chat("c", 30.0), chat("d", 20.0), chat("e", 10.0), chat("z", 99.0, archived = true))
    private val statuses = mapOf(
        "c" to RowStatus(running = true),
        "d" to RowStatus(waiting = Waiting.Approval),
        "e" to RowStatus(unread = true),
    )

    @Test
    fun waitingThenRunningThenUnreadThenTheRestByActivity() {
        val cards = chatNav4Recents(rows, statuses, openId = null)
        assertEquals(listOf("d", "c", "e", "a", "b"), cards.map { it.session.id })
        assertEquals(listOf(RecentKind.Waiting, RecentKind.Running, RecentKind.Unread, RecentKind.Recent, RecentKind.Recent), cards.map { it.kind })
    }

    @Test
    fun anUnreadChatStillRunningCountsAsRunning() {
        assertEquals(RecentKind.Running, recentKindOf(RowStatus(unread = true, running = true)))
    }

    @Test
    fun theOpenChatStaysAmongThemPastTheLimit() {
        val cards = chatNav4Recents(rows, statuses, openId = "b", limit = 3)
        assertEquals(3, cards.size)
        assertTrue(cards.any { it.session.id == "b" })
    }

    @Test
    fun aSwipeGoesToTheNextOrPreviousCardAndStopsAtTheEnds() {
        val cards = chatNav4Recents(rows, statuses, openId = "e")
        assertEquals("a", chatNav4Neighbour(cards, "e", forward = true)?.id)
        assertEquals("c", chatNav4Neighbour(cards, "e", forward = false)?.id)
        assertNull(chatNav4Neighbour(cards, "d", forward = false))
        assertNull(chatNav4Neighbour(cards, "b", forward = true))
        // From a new chat, forward is the first card and back is nowhere.
        assertEquals("d", chatNav4Neighbour(cards, null, forward = true)?.id)
        assertNull(chatNav4Neighbour(cards, null, forward = false))
    }

    private fun TwoFingerTracker.feed(vararg steps: Map<Long, Offset>, consumed: Boolean = false): List<TwoFingerGesture> =
        steps.mapNotNull { update(it, consumed) }

    @Test
    fun twoFingersSwipedLeftGoForwardOnce() {
        val t = TwoFingerTracker(swipePx = 100f)
        val made = t.feed(
            mapOf(1L to Offset(300f, 400f)),
            mapOf(1L to Offset(300f, 400f), 2L to Offset(320f, 600f)),
            mapOf(1L to Offset(240f, 405f), 2L to Offset(260f, 604f)),
            mapOf(1L to Offset(150f, 410f), 2L to Offset(170f, 610f)),
            mapOf(1L to Offset(50f, 410f), 2L to Offset(70f, 610f)),
        )
        assertEquals(listOf<TwoFingerGesture>(TwoFingerGesture.Swipe(forward = true)), made)
    }

    @Test
    fun rightToLeftLayoutsTurnTheDirectionRound() {
        val t = TwoFingerTracker(swipePx = 100f)
        t.update(mapOf(1L to Offset(300f, 400f), 2L to Offset(320f, 600f)), false, rtl = true)
        val made = t.update(mapOf(1L to Offset(150f, 400f), 2L to Offset(170f, 600f)), false, rtl = true)
        assertEquals(TwoFingerGesture.Swipe(forward = false), made)
    }

    @Test
    fun fingersComingTogetherArePinch() {
        val t = TwoFingerTracker(swipePx = 100f)
        val made = t.feed(
            mapOf(1L to Offset(100f, 300f), 2L to Offset(400f, 700f)),
            mapOf(1L to Offset(200f, 420f), 2L to Offset(300f, 560f)),
        )
        assertEquals(listOf<TwoFingerGesture>(TwoFingerGesture.Pinch), made)
    }

    @Test
    fun oneFingerOrAScrollAlongIsNothing() {
        val one = TwoFingerTracker(swipePx = 100f)
        assertTrue(one.feed(mapOf(1L to Offset(300f, 400f)), mapOf(1L to Offset(50f, 400f))).isEmpty())
        val scroll = TwoFingerTracker(swipePx = 100f)
        assertTrue(
            scroll.feed(
                mapOf(1L to Offset(300f, 400f), 2L to Offset(320f, 600f)),
                mapOf(1L to Offset(300f, 250f), 2L to Offset(320f, 450f)),
                mapOf(1L to Offset(150f, 250f), 2L to Offset(170f, 450f)),
            ).isEmpty(),
        )
    }

    @Test
    fun aFingerAlreadySlidingAWideTableNeverBecomesASwipe() {
        val t = TwoFingerTracker(swipePx = 100f)
        val made = t.feed(
            mapOf(1L to Offset(300f, 400f)),
            mapOf(1L to Offset(200f, 400f)),
            mapOf(1L to Offset(200f, 400f), 2L to Offset(220f, 600f)),
            mapOf(1L to Offset(50f, 400f), 2L to Offset(70f, 600f)),
        )
        assertTrue(made.isEmpty())
    }

    @Test
    fun movementAViewUnderTheFingersTookRulesTheTouchOutUntilAllLift() {
        val t = TwoFingerTracker(swipePx = 100f)
        assertNull(t.update(mapOf(1L to Offset(300f, 400f), 2L to Offset(320f, 600f)), othersConsumed = true))
        assertNull(t.update(mapOf(1L to Offset(100f, 400f), 2L to Offset(120f, 600f)), othersConsumed = false))
        // Every finger up: the next touch starts afresh.
        t.update(emptyMap(), false)
        t.update(mapOf(1L to Offset(300f, 400f), 2L to Offset(320f, 600f)), false)
        assertEquals(TwoFingerGesture.Swipe(forward = true), t.update(mapOf(1L to Offset(100f, 400f), 2L to Offset(120f, 600f)), false))
    }

    @Test
    fun onlySidewaysMovementCountsAsAnotherViewsOwn() {
        assertTrue(sidewaysMove(Offset(10f, 2f)))
        assertTrue(!sidewaysMove(Offset(1f, 12f)))
    }

    @Test
    fun marksFollowTheListsRules() {
        val marks = chatNav4Statuses(rows, waiting = mapOf("d" to Waiting.Approval), running = mapOf("c" to true), seen = null)
        assertEquals(setOf("c", "d"), marks.keys)
        assertTrue(marks.getValue("c").running)
    }
}
