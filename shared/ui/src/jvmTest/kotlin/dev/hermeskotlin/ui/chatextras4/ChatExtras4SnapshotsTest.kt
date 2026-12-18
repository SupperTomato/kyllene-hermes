package dev.hermeskotlin.ui.chatextras4

import com.composables.icons.lucide.CircleCheck
import dev.hermeskotlin.core.chat.ToolReceipt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquareKanban
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.chatextras4.ChatReplays
import dev.hermeskotlin.core.chatextras4.CutShort
import dev.hermeskotlin.core.chatextras4.ForMeTask
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.skyBottom
import dev.hermeskotlin.designsystem.skyTop
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/** chatextras4's new views, drawn in Night and Dawn to build/magpie-snapshots to look at. Invented data only. */
class ChatExtras4SnapshotsTest {
    private val tasks = listOf(
        ForMeTask("t1", "Sign in to the fixture portal and approve the invoice", 1),
        ForMeTask("t2", "Call Sam at the office about Monday", 2, by = ForMeTask.BY_AGENT),
        ForMeTask("t3", "Bring your passport", 3, doneAt = 4),
    )

    @Composable
    private fun Cards() {
        // As in the chat: the reply column 16dp in, the banners above the composer at the same 16dp (their own padding).
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ReceiptCard(ToolReceipt.Job("create", "j1", "Morning brief", "0 7 * * *", "2026-12-19T07:00:00+00:00", listOf("origin"), paused = false, offline = false))
                ReceiptCard(ToolReceipt.Task("t_9", null, "Book the fixture venue", "ops", "todo", "t_8"))
                ReceiptCard(ToolReceipt.Memory(user = false, actions = mapOf("add" to 1, "patch" to 2), pending = true, unchanged = false))
                ReceiptCardView(Lucide.ListChecks, "Hermes needs you to do 2 things", listOf("Sign the fixture form", "Call the bank"), null, null, null)
                CutShortCardView(CutShort.Truncated) {}
                CutShortCardView(CutShort.OutOfSteps) {}
            }
            PullOfferView(PullState.Offer("desktop"), {}, {})
            PullOfferView(PullState.Unsupported, {}, {})
            NoteRow("The gateway is back.", Lucide.CircleCheck, Theme[colors][dev.hermeskotlin.designsystem.success]) {}
        }
    }

    @Test
    fun theCardsDraw() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            assertTrue(magpieLunaSnapshot("chatextras4-cards-$mode", 360, 1100, dark) { Cards() }.length() > 0)
            assertTrue(magpieLunaSnapshot("chatextras4-cards-cover-$mode", 340, 350, dark) { Cards() }.length() > 0)
            // The cover screen's lower half: Continue and the banners.
            assertTrue(magpieLunaSnapshot("polish4-cx-cover-banners-$mode", 340, 350, dark) {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { CutShortCardView(CutShort.Truncated) {} }
                    PullOfferView(PullState.Offer("desktop"), {}, {})
                    NoteRow("The gateway is back.", Lucide.CircleCheck, Theme[colors][dev.hermeskotlin.designsystem.success]) {}
                }
            }.length() > 0)
        }
    }

    @Test
    fun forMeDraws() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            val file = magpieLunaSnapshot("chatextras4-forme-$mode", 360, 900, dark) {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    ForMeListView(tasks, {}, {}, {}, {})
                    AddForMeView(listOf("Sign in to the fixture portal", "Approve the invoice", "Bring your passport on Monday."), setOf("Approve the invoice"), {}, {})
                }
            }
            assertTrue(file.length() > 0)
        }
    }

    @Test
    fun theReplayAndVideoReviewDraw() {
        val messages = listOf(
            ChatMessage.User("u1", "Mail fixture.person@example.com the Q3 report from /home/fixture/q3.pdf"),
            ChatMessage.Assistant("a1", text = "Sent it. The key sk-proj-ABCDEFGHIJKLMNOPQRSTUV123456 stays private.", tools = listOf(ToolActivity("t1", "terminal"))),
        )
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            val file = magpieLunaSnapshot("chatextras4-replay-$mode", 360, 900, dark) {
                val replay = remember { ChatReplays.build("Quarterly report for the fixture team", null, "fixture-model", messages) }
                val measurer = rememberTextMeasurer()
                val colors = ReplayCardColors(Theme[colors][skyTop], Theme[colors][skyBottom], Theme[colors][accentText], Theme[colors][dev.hermeskotlin.designsystem.text], Theme[colors][textSecondary])
                val card = remember(colors) { drawReplayCard(replay, measurer, colors, ReplayCardWords("Hermes replay", "Prompts 1 · Replies 1 · Tool calls 1", "Shared with Luna’s Safe Share")) }
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ReplaySheetView(true, {}, replay, card, null, {}, {}, {}, {})
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        VideoReviewBody(VideoCapture(null, 75, 180_000_000))
                    }
                }
            }
            assertTrue(file.length() > 0)
        }
    }
}
