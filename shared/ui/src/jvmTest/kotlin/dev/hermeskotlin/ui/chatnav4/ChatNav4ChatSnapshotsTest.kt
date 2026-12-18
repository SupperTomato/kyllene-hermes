package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.Waiting
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.sessions.RowStatus
import kotlin.test.Test

/**
 * chatnav4's chat-screen views in Night and Dawn at phone width and on the cover screen: the recents switcher's
 * cards, the sticky prompt over a long reply and the timeline rail being dragged. All data is invented.
 */
class ChatNav4ChatSnapshotsTest {
    private val now = System.currentTimeMillis() / 1000.0
    private val sizes = listOf(Triple("phone", 360, 780), Triple("cover", COVER_W, COVER_H))

    private val sessions = listOf(
        SessionSummary("a", title = "Deploy the blog", preview = "Allow running the migration?", lastActive = now - 300),
        SessionSummary("b", title = "Nightly backups", preview = "Checking the second pool", lastActive = now - 60),
        SessionSummary("c", title = "Trip to Kyoto", preview = "Here are two easy days", lastActive = now - 900),
        SessionSummary("d", title = "Grocery list", preview = "Added oat milk", lastActive = now - 7200),
        SessionSummary("e", title = "Reading notes", preview = "Chapter four in short", lastActive = now - 86_400),
    )
    private val statuses = mapOf("a" to RowStatus(waiting = Waiting.Approval), "b" to RowStatus(running = true), "c" to RowStatus(unread = true))

    @Test
    fun recentsCards() {
        val cards = chatNav4Recents(sessions, statuses, openId = "d")
        for ((mode, scheme) in chatNav4Modes) for ((size, w, h) in sizes) {
            chatNav4Snapshot("chatnav4-recents-$size-$mode", scheme, widthDp = w, heightDp = h) {
                Box(Modifier.fillMaxSize()) {
                    FakeTranscript(longReply = false)
                    RecentsCards(cards, openId = "d", top = 0.dp, bottom = 0.dp, onOpen = {}, onRefresh = {}, onClose = {})
                }
            }
        }
    }

    private val transcript: List<ChatMessage> = buildList {
        for (i in 1..6) {
            add(ChatMessage.User("u$i", "Question $i: what changed in the build after the Gradle 9.9 update, and what should I check first?"))
            add(ChatMessage.Assistant("a$i", "Answer $i"))
        }
    }

    @Composable
    private fun FakeTranscript(longReply: Boolean, first: Int = 0) {
        val list = rememberLazyListState(first)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(16.dp)) {
            items(transcript) { m ->
                val words = if (m is ChatMessage.User) m.text else "The build moved to Gradle 9.9.4 and Coil 3.7.0. ".repeat(if (longReply) 14 else 3)
                Text(words, style = Theme[typography][body], color = Theme[colors][if (m is ChatMessage.User) textSecondary else text], modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
        }
    }

    @Test
    fun stickyPromptAndRail() {
        for ((mode, scheme) in chatNav4Modes) for ((size, w, h) in sizes) {
            chatNav4Snapshot("chatnav4-sticky-rail-$size-$mode", scheme, widthDp = w, heightDp = h) {
                Box(Modifier.fillMaxSize()) {
                    val list = rememberLazyListState(5)
                    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 24.dp, top = 16.dp, bottom = 16.dp)) {
                        items(transcript) { m ->
                            val words = if (m is ChatMessage.User) m.text else "The build moved to Gradle 9.9.4 and Coil 3.7.0, so the first check is the configuration cache. ".repeat(12)
                            Text(words, style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        }
                    }
                    StickyPrompt(transcript, list, top = 0.dp, onJump = {})
                    TimelineRail(transcript, list, top = 0.dp, bottom = 0.dp, onJump = {}, previewFocus = 0.8f)
                }
            }
        }
    }
}
