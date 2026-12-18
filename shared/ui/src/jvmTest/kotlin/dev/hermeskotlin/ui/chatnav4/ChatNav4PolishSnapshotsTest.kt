package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.chatlist4.CrossRoomMember
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.ui.chatlist4.CreateCrossRoomDialog
import dev.hermeskotlin.ui.home.LunaChatRow
import dev.hermeskotlin.ui.sessions.AttentionFilter
import dev.hermeskotlin.ui.sessions.ChatFiltersSheet
import dev.hermeskotlin.ui.sessions.ChatListSortChip
import dev.hermeskotlin.ui.sessions.ChatSort
import dev.hermeskotlin.ui.sessions.RowStatus
import dev.hermeskotlin.ui.sessions.SessionRow
import dev.hermeskotlin.ui.sessions.chatOriginBadge
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * chatlist4's three views after the polish (item 0 of chatnav4), in Night and Dawn at phone width and on the cover
 * screen: the chat list with another gateway's rows badged, the new-room dialog, the sort and filter sheet.
 */
class ChatNav4PolishSnapshotsTest {
    private val now = System.currentTimeMillis()
    private fun ago(minutes: Long) = (now - minutes * 60_000) / 1000.0

    private val rows = listOf(
        Triple(SessionSummary("c", title = "Grocery list", preview = "Added oat milk", lastActive = ago(90)), null, null),
        Triple(
            SessionSummary("b", title = "Nightly backups", preview = "All 3 disks are fine, the pool scrub finished at 04:10 with no errors and 2.1 TB free", lastActive = ago(30)),
            chatOriginBadge("Box", "ops"), null,
        ),
        Triple(SessionSummary("d", title = "Sketch the garden shed plans for spring", preview = "Here is a first layout", lastActive = ago(12)), chatOriginBadge("Mac", "default"), RowStatus(unread = true)),
        Triple(SessionSummary("a", title = "Trip to Kyoto", preview = "Plan two easy days", lastActive = ago(2)), null, RowStatus(unread = true)),
    )

    @Test
    fun badgeNamesGatewayAndLeavesDefaultProfileOut() {
        assertEquals("Box \u00B7 ops", chatOriginBadge("Box", "ops"))
        assertEquals("Mac", chatOriginBadge("Mac", "default"))
        assertEquals("Mac", chatOriginBadge("Mac", null))
    }

    @Test
    fun chatList() {
        for ((mode, scheme) in chatNav4Modes) {
            for ((size, w, h) in listOf(Triple("phone", 360, 400), Triple("cover", COVER_W, COVER_H))) {
                chatNav4Snapshot("chatnav4-polish-list-$size-$mode", scheme, widthDp = w, heightDp = h) {
                    Column(Modifier.padding(top = 12.dp)) {
                        ChatListSortChip(ChatSort.Title, changed = true, onClick = {})
                        Column(Modifier.padding(horizontal = 12.dp)) {
                            rows.forEachIndexed { i, (s, origin, status) ->
                                LunaChatRow(s, status, draft = false, selected = false, first = i == 0, last = i == rows.lastIndex, onClick = {}, onActions = {}, origin = origin)
                            }
                        }
                    }
                }
            }
            // The desktop sidebar's row, with the badge after the title.
            chatNav4Snapshot("chatnav4-polish-sidebar-$mode", scheme, widthDp = 300, heightDp = 220) {
                Column(Modifier.padding(12.dp)) {
                    rows.forEach { (s, origin, status) ->
                        SessionRow(s, selected = false, showSnippet = false, status = status, onClick = {}, onActions = {}, origin = origin)
                    }
                }
            }
        }
    }

    @Test
    fun newRoomDialog() {
        val candidates = listOf(
            CrossRoomMember("https://here.fixture.example", "Home", "default", "Hermes"),
            CrossRoomMember("https://mac.fixture.example", "Mac", "scribe", "Scribe"),
            CrossRoomMember("https://box.fixture.example", "Box", "ops", "Ops"),
            CrossRoomMember("https://box.fixture.example", "Box", "default", "Hermes"),
        )
        for ((mode, scheme) in chatNav4Modes) {
            for ((size, w, h) in listOf(Triple("phone", 360, 780), Triple("cover", COVER_W, COVER_H))) {
                chatNav4Snapshot("chatnav4-polish-new-room-$size-$mode", scheme, widthDp = w, heightDp = h) {
                    CreateCrossRoomDialog(visible = true, candidates = candidates, onDismiss = {}, onCreate = { _, _ -> }, initialPicked = setOf(candidates[1].key, candidates[2].key))
                }
            }
        }
    }

    @Test
    fun filterSheet() {
        val sessions = listOf(SessionSummary("a", model = "claude-sonnet"), SessionSummary("b", model = "gpt-5"))
        for ((mode, scheme) in chatNav4Modes) {
            for ((size, w, h) in listOf(Triple("phone", 360, 780), Triple("cover", COVER_W, COVER_H))) {
                chatNav4Snapshot("chatnav4-polish-filter-sheet-$size-$mode", scheme, widthDp = w, heightDp = h) {
                    ChatFiltersSheet(
                        visible = true, sessions = sessions, sort = ChatSort.Title, show = AttentionFilter.Unread, model = null,
                        hideScheduled = true, pinsFirst = true, runningCount = 1, needsAttentionCount = 2,
                        onDismiss = {}, onSort = {}, onShow = {}, onModel = {}, onHideScheduled = {}, onPinsFirst = {}, onReset = {},
                    )
                }
            }
        }
    }
}
