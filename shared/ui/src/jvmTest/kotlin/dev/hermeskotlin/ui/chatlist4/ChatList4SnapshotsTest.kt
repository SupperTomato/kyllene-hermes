package dev.hermeskotlin.ui.chatlist4

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chatlist4.AwayBots
import dev.hermeskotlin.core.chatlist4.CrossRoom
import dev.hermeskotlin.core.chatlist4.CrossRoomEntry
import dev.hermeskotlin.core.chatlist4.CrossRoomMember
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.profiles.Profile
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.MoonlightDawn
import dev.hermeskotlin.designsystem.MoonlightNight
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.SkyBackground
import dev.hermeskotlin.ui.home.LunaChatRow
import dev.hermeskotlin.ui.sessions.AttentionFilter
import dev.hermeskotlin.ui.sessions.ChatFiltersSheet
import dev.hermeskotlin.ui.sessions.ChatListSortChip
import dev.hermeskotlin.ui.sessions.ChatSort
import dev.hermeskotlin.ui.sessions.RowStatus
import dev.hermeskotlin.ui.sessions.chatOrigin
import dev.hermeskotlin.ui.sessions.withOrigin
import dev.hermeskotlin.ui.shell.LunaShellTestTheme
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * chatlist4's new views drawn to `shared/ui/build/magpie-snapshots/chatlist4-*.png` (2x) in Night and Dawn: the chat
 * list with another gateway's chats, the sort and filter sheet, the Bots roster's other gateways and rooms, a room
 * across gateways (phone and cover size), making one, and the settings rows. All data is invented.
 */
class ChatList4SnapshotsTest {

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)
    private val now = System.currentTimeMillis()
    private fun ago(minutes: Long) = (now - minutes * 60_000) / 1000.0

    private val mac = SavedGateway("https://mac.fixture.example", name = "Mac")
    private val box = SavedGateway("https://box.fixture.example", name = "Box")
    private val scribe = CrossRoomMember(mac.url, "Mac", "scribe", "Scribe")
    private val ops = CrossRoomMember(box.url, "Box", "ops", "Ops")
    private val room = CrossRoom(
        "r1", "Trip planning", listOf(scribe, ops),
        entries = listOf(
            CrossRoomEntry("1", true, name = "You", text = "Plan two easy days in Kyoto, and check the train times.", at = now - 600_000),
            CrossRoomEntry("2", false, scribe.key, "Scribe", "Mac", "Day one: Fushimi Inari early, then Gion in the evening. Day two: Arashiyama.", now - 540_000),
            CrossRoomEntry("3", false, ops.key, "Ops", "Box", "The 08:12 Nozomi gets you there by 10:30; I added it to the calendar.", now - 500_000),
        ),
    )

    private fun snapshot(name: String, scheme: ColorScheme, widthDp: Int = 360, heightDp: Int = 780, content: @Composable () -> Unit): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        ImageComposeScene((widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale), coroutineContext = Dispatchers.Unconfined + handler) {
            LunaShellTestTheme(scheme, null, "en", 1f) {
                SkyBackground(Modifier.fillMaxSize().background(Theme[colors][background]), stars = false) { content() }
            }
        }.use { scene ->
            var image = scene.render(0)
            for (frame in 1..10) {
                Thread.sleep(60)
                image = scene.render(frame * 100_000_000L)
            }
            out.writeBytes(requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
        }
        errors.firstOrNull { "during measure layout" !in it.message.orEmpty() }?.let { throw it }
        assertTrue(out.length() > 1000, "nothing drawn to $out")
        return out
    }

    @Test
    fun chatListWithAnotherGateway() {
        val rows = listOf(
            Triple(SessionSummary("c", title = "Grocery list", preview = "Added oat milk", lastActive = ago(90)), chatOrigin("Home", "default"), null),
            Triple(SessionSummary("b", title = "Nightly backups", preview = "All 3 disks are fine", lastActive = ago(30)), chatOrigin("Box", "ops"), null),
            Triple(SessionSummary("a", title = "Trip to Kyoto", preview = "Plan two easy days", lastActive = ago(2)), chatOrigin("Home", "default"), RowStatus(unread = true)),
        )
        for ((mode, scheme) in modes) {
            snapshot("chatlist4-list-$mode", scheme, heightDp = 360) {
                Column(Modifier.padding(top = 12.dp)) {
                    ChatListSortChip(ChatSort.Title, changed = true, onClick = {})
                    Column(Modifier.padding(horizontal = 12.dp)) {
                        rows.forEachIndexed { i, (s, origin, status) ->
                            LunaChatRow(s, status, draft = false, selected = false, first = i == 0, last = i == rows.lastIndex, onClick = {}, onActions = {}, projectLabel = withOrigin(origin, null))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun filterSheet() {
        val sessions = listOf(SessionSummary("a", model = "claude-sonnet"), SessionSummary("b", model = "gpt-5"))
        for ((mode, scheme) in modes) {
            snapshot("chatlist4-filter-sheet-$mode", scheme) {
                ChatFiltersSheet(
                    visible = true, sessions = sessions, sort = ChatSort.Title, show = AttentionFilter.Unread, model = null,
                    hideScheduled = true, pinsFirst = true, runningCount = 1, needsAttentionCount = 2,
                    onDismiss = {}, onSort = {}, onShow = {}, onModel = {}, onHideScheduled = {}, onPinsFirst = {}, onReset = {},
                )
            }
        }
    }

    @Test
    fun rosterAcrossGateways() {
        val away = listOf(
            AwayBots(box, listOf(Profile("default", isDefault = true), Profile("ops", displayName = "Ops", description = "Keeps the servers up")), loading = false),
            AwayBots(mac, failed = true, loading = false),
        )
        for ((mode, scheme) in modes) {
            snapshot("chatlist4-roster-$mode", scheme, heightDp = 520) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
                    awayBotSections(away) {}
                    crossRoomSection(listOf(room), canMake = true, onOpen = {}, onNew = {}, onDelete = {})
                }
            }
        }
    }

    @Test
    fun roomAcrossGateways() {
        for ((mode, scheme) in modes) {
            snapshot("chatlist4-room-$mode", scheme) {
                CrossRoomView(room, waiting = setOf(ops.key), onOpenSidebar = {}, onBack = {}, onSend = {})
            }
            // The Flip's cover screen.
            snapshot("chatlist4-room-cover-$mode", scheme, widthDp = 340, heightDp = 350) {
                CrossRoomView(room, waiting = emptySet(), onOpenSidebar = {}, onBack = {}, onSend = {})
            }
        }
    }

    @Test
    fun makingARoom() {
        val candidates = listOf(CrossRoomMember("https://here.fixture.example", "Home", "default", "Hermes"), scribe, ops, CrossRoomMember(box.url, "Box", "default", "Hermes"))
        for ((mode, scheme) in modes) {
            snapshot("chatlist4-new-room-$mode", scheme) {
                CreateCrossRoomDialog(visible = true, candidates = candidates, onDismiss = {}, onCreate = { _, _ -> })
            }
        }
    }

    @Test
    fun settingsRows() {
        for ((mode, scheme) in modes) {
            snapshot("chatlist4-settings-$mode", scheme, heightDp = 640) {
                Column(Modifier.padding(12.dp)) { ChatList4SettingsRows(AppSettings(chatList4Relay = true)) {} }
            }
        }
    }
}
