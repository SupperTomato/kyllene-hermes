package dev.hermeskotlin.ui.chatnav4

import dev.hermeskotlin.core.chat.Waiting
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.ui.sessions.ChatListSortChip
import dev.hermeskotlin.ui.sessions.ChatSort
import dev.hermeskotlin.ui.sessions.RowStatus
import kotlin.test.Test

/** Catch-up's deck (chatnav4 item 4) in Night and Dawn, at phone width and on the cover screen. Invented chats. */
class ChatNav4CatchUpSnapshotsTest {
    private val now = System.currentTimeMillis() / 1000.0
    private val rows = listOf(
        SessionSummary("a", title = "Deploy the blog", preview = "The migration needs your approval before it runs on the server.", lastActive = now - 300),
        SessionSummary("b", title = "Nightly backups", preview = "All 3 disks are fine; the second pool finished its scrub at 04:10.", lastActive = now - 3600),
        SessionSummary("c", title = "Trip to Kyoto", preview = "Here are two easy days", lastActive = now - 7200),
    )
    private val statuses = mapOf("a" to RowStatus(waiting = Waiting.Approval), "b" to RowStatus(unread = true), "c" to RowStatus(unread = true))

    @Test
    fun deck() {
        val dealt = CatchUpDeck.deal(rows, statuses)
        for ((mode, scheme) in chatNav4Modes) {
            for ((size, w, h) in listOf(Triple("phone", 360, 780), Triple("cover", COVER_W, COVER_H))) {
                chatNav4Snapshot("chatnav4-catchup-$size-$mode", scheme, widthDp = w, heightDp = h) {
                    BottomSheet(visible = true, onDismiss = {}) {
                        CatchUpDeckView(dealt.decide(CatchUpVerdict.Kept).undo().first.let { if (size == "phone") it else it.decide(CatchUpVerdict.Read) }, statuses, {}, {}, {}, {})
                    }
                }
            }
            chatNav4Snapshot("chatnav4-catchup-chip-$mode", scheme, widthDp = 360, heightDp = 80) {
                ChatListSortChip(ChatSort.Recent, changed = false, onClick = {}, catchUp = 3, onCatchUp = {})
            }
            chatNav4Snapshot("chatnav4-catchup-done-$mode", scheme, widthDp = 360, heightDp = 400) {
                BottomSheet(visible = true, onDismiss = {}) {
                    CatchUpDeckView(dealt.decide(CatchUpVerdict.Read).decide(CatchUpVerdict.Kept).decide(CatchUpVerdict.Read), statuses, {}, {}, {}, {})
                }
            }
        }
    }
}
