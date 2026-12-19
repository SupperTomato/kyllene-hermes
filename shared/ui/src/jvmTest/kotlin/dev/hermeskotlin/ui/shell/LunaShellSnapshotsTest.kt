package dev.hermeskotlin.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.appearance3.Appearance3HighContrast
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.home.LunaCoverHome
import dev.hermeskotlin.ui.home.LunaHomeEmptyKind
import dev.hermeskotlin.ui.sessions.LunaHomeSample
import dev.hermeskotlin.ui.sessions.RowStatus
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.Waiting
import dev.hermeskotlin.ui.chat.ChatView
import dev.hermeskotlin.ui.chat.ModelPickerState
import dev.hermeskotlin.ui.preview.PreviewChatActions
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.VoiceChatState
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Luna's shell drawn to `shared/ui/build/magpie-snapshots/luna-shell-*.png` (2x) in Night and Dawn, to compare with
 * the mockup's Home and Menu phones: Home with its stars, Home empty and offline, a chat's long-press sheet, the menu
 * sheet, Edit this menu, the wide sidebar beside a page at 1280×800, and the Flip's cover screen. All data is invented.
 */
class LunaShellSnapshotsTest {

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)
    private val systemLocale = Locale.getDefault()

    @AfterTest
    fun restoreLocale() {
        Locale.setDefault(systemLocale)
    }

    /** The rows say their ages against the wall clock, so the invented chats are dated from it. */
    private val now = System.currentTimeMillis()
    private fun ago(minutes: Long) = (now - minutes * 60_000) / 1000.0

    private val chats = listOf(
        SessionSummary("kyoto", title = "Trip to Kyoto", preview = "Plan two easy days in Kyoto", lastActive = ago(1), pinned = true),
        SessionSummary("pendant", title = "Fix the pendant link", preview = "The notify handler now reconnects on its own", lastActive = ago(40), pinned = true),
        SessionSummary("brief", title = "Morning brief", preview = "3 meetings, rain after 4 pm, a parcel arrives", lastActive = ago(13 * 60), source = "cron"),
        SessionSummary("grocery", title = "Grocery list", preview = "Added oat milk and limes.", lastActive = ago(14 * 60)),
        SessionSummary("deploy", title = "Approve the deploy", preview = "Restart the staging box?", lastActive = ago(20)),
        SessionSummary("watchface", title = "Watch face ideas", preview = "Four layouts for the round screen", lastActive = ago(2 * 24 * 60)),
        SessionSummary("tax", title = "Tax receipts", preview = "Sort these by month", lastActive = ago(4 * 24 * 60)),
        SessionSummary("router", title = "Router firmware", preview = "2 devices are still on the old version", lastActive = ago(12 * 24 * 60)),
    )
    private val statuses = mapOf(
        "kyoto" to RowStatus(running = true),
        "pendant" to RowStatus(unread = true),
        "grocery" to RowStatus(unread = true),
    )
    private val busyStatuses = statuses + ("deploy" to RowStatus(waiting = Waiting.Approval))

    private fun snapshot(
        name: String,
        scheme: ColorScheme,
        widthDp: Int = 360,
        heightDp: Int = 880,
        stars: Boolean = false,
        contrast: Appearance3HighContrast? = null,
        language: String = "en",
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        val sceneThread = SceneThread()
        ImageComposeScene((widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale, fontScale), coroutineContext = sceneThread + handler) {
            LunaShellTestTheme(scheme, contrast, language, fontScale) {
                SkyBackground(Modifier.fillMaxSize().background(Theme[colors][background]), stars = stars) { content() }
            }
        }.use { scene ->
            var image = sceneThread.render(scene, 0)
            for (frame in 1..10) {
                Thread.sleep(60)
                image = sceneThread.render(scene, frame * 100_000_000L)
            }
            out.writeBytes(requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
        }
        errors.firstOrNull { "during measure layout" !in it.message.orEmpty() }?.let { throw it }
        assertTrue(out.length() > 1000, "nothing drawn to $out")
        return out
    }

    @Test
    fun home() {
        for ((mode, scheme) in modes) {
            snapshot("luna-shell-home-$mode", scheme, stars = true) { LunaHomeSample(chats, statuses, nowMillis = now) }
        }
    }

    @Test
    fun homeEmptyAndOffline() {
        for ((mode, scheme) in modes) {
            snapshot("luna-shell-home-empty-$mode", scheme) { LunaHomeSample(emptyList(), empty = LunaHomeEmptyKind.FirstRun, nowMillis = now) }
            snapshot("luna-shell-home-offline-$mode", scheme) {
                LunaHomeSample(emptyList(), empty = LunaHomeEmptyKind.Offline, hour = 9, moon = null, nowMillis = now)
            }
        }
    }

    @Test
    fun homesLongPressMenu() {
        for ((mode, scheme) in modes) {
            snapshot("luna-shell-longpress-$mode", scheme) { LunaHomeSample(chats, statuses, actionsFor = chats[3], nowMillis = now) }
        }
    }

    @Test
    fun theMenuSheetAndItsEditor() {
        for ((mode, scheme) in modes) {
            snapshot("luna-shell-menu-$mode", scheme) { LunaHomeSample(chats, statuses, menuOpen = true, nowMillis = now) }
            val edited = AppSettings(lunaMenuHidden = listOf(LunaDestination.Plugins.name), lunaMenuOrder = listOf("Magpie"))
            snapshot("luna-shell-edit-$mode", scheme) { LunaHomeSample(chats, statuses, editOpen = true, editSettings = edited, nowMillis = now) }
        }
    }

    @Test
    fun theWideSidebarBesideAPage() {
        for ((mode, scheme) in modes) {
            snapshot("luna-shell-wide-$mode", scheme, widthDp = 1280, heightDp = 800) {
                CompositionLocalProvider(LocalDesktopLayout provides true) {
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(304.dp).fillMaxHeight().background(Theme[colors][sidebar])) {
                            LunaHomeSample(chats, busyStatuses, mode = LunaListMode.Nav, selectedId = "kyoto", selectedPage = null, nowMillis = now)
                        }
                        Box(Modifier.width(1.dp).fillMaxHeight().background(Theme[colors][stroke]))
                        Box(Modifier.fillMaxSize()) { WideChat() }
                    }
                }
            }
        }
    }

    /** The open chat beside the list, as the main area shows it. */
    @Composable
    private fun WideChat() {
        val messages = listOf(
            ChatMessage.User("u1", "Plan two easy days in Kyoto in March. Temples, and one great ramen place."),
            ChatMessage.Assistant("a1", text = "Here's an easy-paced plan, with the temples early before the crowds:\n\n- **Day 1** Fushimi Inari at 8, Gion at dusk\n- **Day 2** Bamboo grove, riverside tea"),
        )
        ChatView(
            title = "Trip to Kyoto", state = ChatState(storedSessionId = "kyoto", historyLoaded = true, messages = messages),
            picker = ModelPickerState(), connected = true,
            attachments = emptyList(), attachmentError = null, voiceChat = VoiceChatState(),
            dictation = DictationState(), suggestions = emptyList(), sprite = null,
            placeholder = "Message Hermes", notice = null, actions = PreviewChatActions(),
            readUpTo = null, onReadLatest = null,
            onOpenSidebar = {}, onNewChat = null, onOpenMenu = null, onOpenModels = {},
            onAttach = {}, onDictate = {}, onVoiceChat = {}, onOpenPets = {}, onViewImage = {}, onNotice = {},
        )
    }

    @Test
    fun homeMenuEditorAndCoverAtLargeTextAndHighContrast() {
        val edited = AppSettings(lunaMenuHidden = listOf(LunaDestination.Plugins.name))
        for ((mode, scheme) in modes) {
            val contrast = if (scheme == MoonlightNight) Appearance3HighContrast.Cobalt else Appearance3HighContrast.Amber
            snapshot("luna-shell-home-130-$mode", scheme, contrast = contrast, language = "de", fontScale = 1.3f) {
                LunaHomeSample(chats, statuses, nowMillis = now)
            }
            snapshot("luna-shell-menu-130-$mode", scheme, contrast = contrast, language = "de", fontScale = 1.3f) {
                LunaHomeSample(chats, statuses, menuOpen = true, nowMillis = now)
            }
            snapshot("luna-shell-edit-130-$mode", scheme, contrast = contrast, language = "de", fontScale = 1.3f) {
                LunaHomeSample(chats, statuses, editOpen = true, editSettings = edited, nowMillis = now)
            }
            val cover = snapshot("luna-shell-cover-130-$mode", scheme, 340, 350, contrast = contrast, language = "pt-BR", fontScale = 1.3f) {
                LunaCoverHome(chats.take(2), statuses, onOpen = {}, onTalk = {}, onAll = {})
            }
            val image = ImageIO.read(cover)
            val ground = contrast.swatch(dark = scheme == MoonlightNight).first or 0xFF000000.toInt()
            assertEquals(ground, image.getRGB(image.width / 2, image.height - 2), "Cover ground in $mode")
        }
    }

    @Test
    fun theFlipsCoverScreen() {
        for ((mode, scheme) in modes) {
            snapshot("luna-shell-cover-$mode", scheme, widthDp = 340, heightDp = 350) {
                LunaCoverHome(chats.take(2), statuses, onOpen = {}, onTalk = {}, onAll = {})
            }
        }
    }
}
