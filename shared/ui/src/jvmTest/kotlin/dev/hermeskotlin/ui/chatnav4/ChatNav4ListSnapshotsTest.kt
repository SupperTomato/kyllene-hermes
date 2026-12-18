package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.Waiting
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.ChatNav4SmartFolder
import dev.hermeskotlin.designsystem.fade
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.home.LunaChatRow
import dev.hermeskotlin.ui.sessions.RowStatus
import kotlin.test.Test

/**
 * chatnav4's chat-list views in Night and Dawn, at phone width and on the cover screen: smart folders over the list,
 * the chats' emoji, the side-chat strip, and the roster's line for whom a bot's run is for. All data is invented.
 */
class ChatNav4ListSnapshotsTest {
    private val now = System.currentTimeMillis() / 1000.0
    private val sizes = listOf(Triple("phone", 360, 640), Triple("cover", COVER_W, COVER_H))

    private val chats = listOf(
        SessionSummary("s1", title = "Standup: Monday", preview = "Three things from the weekend", lastActive = now - 600),
        SessionSummary("s2", title = "Standup: Tuesday", preview = "The deploy is waiting on you", lastActive = now - 300),
        SessionSummary("k", title = "Trip to Kyoto", preview = "Plan two easy days", lastActive = now - 120),
        SessionSummary("g", title = "Grocery list", preview = "Added oat milk", lastActive = now - 5400),
        SessionSummary("b", title = "Nightly backups", preview = "All 3 disks are fine", lastActive = now - 9000),
    )
    private val statuses = mapOf("s1" to RowStatus(unread = true), "s2" to RowStatus(waiting = Waiting.Approval), "k" to RowStatus(unread = true))

    @Test
    fun smartFoldersOverTheList() {
        val folders = listOf(ChatNav4SmartFolder("Standups", "Standup:"), ChatNav4SmartFolder("Trips", "Trip", alsoInList = true))
        for ((mode, scheme) in chatNav4Modes) for ((size, w, h) in sizes) {
            chatNav4Snapshot("chatnav4-folders-$size-$mode", scheme, widthDp = w, heightDp = h) {
                val state = SmartFoldersState(folders, closed = setOf("Trips"), toggle = {})
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                    val rest = smartFolderItems(this, state, chats, statuses) { s, first, last ->
                        LunaChatRow(s, statuses[s.id], draft = false, selected = false, first = first, last = last, onClick = {}, onActions = {})
                    }
                    item { dev.hermeskotlin.ui.home.LunaSectionLabel("Today") }
                    rest.forEachIndexed { i, s ->
                        item(key = s.id) { LunaChatRow(s, statuses[s.id], draft = false, selected = false, first = i == 0, last = i == rest.lastIndex, onClick = {}, onActions = {}) }
                    }
                }
            }
        }
    }

    @Test
    fun emojiFacesAndSideChatStrip() {
        val emoji = mapOf("k" to "\uD83C\uDFEF", "g" to "\uD83E\uDD5B", "b" to "\uD83D\uDCBE")
        for ((mode, scheme) in chatNav4Modes) {
            chatNav4Snapshot("chatnav4-emoji-$mode", scheme, widthDp = 360, heightDp = 300) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (s in chats.drop(2)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ChatEmojiCircle(s.id, emoji.getValue(s.id), 44.dp)
                            Text(s.displayTitle, style = Theme[typography][body], color = Theme[colors][text])
                        }
                    }
                }
            }
            for ((size, w, h) in sizes) {
                chatNav4Snapshot("chatnav4-side-chats-$size-$mode", scheme, widthDp = w, heightDp = 140) {
                    Column {
                        SideChatChipRow(backTitle = "Trip to Kyoto", children = emptyList(), top = 0.dp, onBack = {}, onOpen = {})
                        SideChatChipRow(backTitle = null, children = listOf("c1" to "Which trains on day two?", "c2" to "Rainy-day plan"), top = 0.dp, onBack = {}, onOpen = {})
                    }
                }
            }
        }
    }

    @Test
    fun whomARunIsFor() {
        val runs = listOf(BotRun(BotRunFor.User, "Deploy"), BotRun(BotRunFor.Bot, null), BotRun(BotRunFor.Routine, "Morning digest"))
        for ((mode, scheme) in chatNav4Modes) {
            chatNav4Snapshot("chatnav4-run-for-$mode", scheme, widthDp = 360, heightDp = 200) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (run in runs) {
                        val ink = botRunInk(run)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Ops", style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.padding(end = 6.dp))
                            Text(botRunLine(run), style = Theme[typography][bodySmall], color = ink, modifier = Modifier.weight(1f))
                            androidx.compose.foundation.layout.Box(Modifier.size(14.dp).background(ink.fade(0.22f), CircleShape), contentAlignment = Alignment.Center) {
                                androidx.compose.foundation.layout.Box(Modifier.size(8.dp).background(ink, CircleShape))
                            }
                        }
                    }
                }
            }
        }
    }
}
