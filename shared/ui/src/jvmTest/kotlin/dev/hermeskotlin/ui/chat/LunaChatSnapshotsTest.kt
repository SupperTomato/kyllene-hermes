package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.MessageSquareReply
import com.composables.icons.lucide.Pencil
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.HermesLook
import dev.hermeskotlin.designsystem.LocalAccentPalette
import dev.hermeskotlin.designsystem.MoonlightDawn
import dev.hermeskotlin.designsystem.MoonlightNight
import dev.hermeskotlin.designsystem.components.LocalLunaMotion
import dev.hermeskotlin.designsystem.components.SkyBackground
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.bots.DecodedBotAvatar
import dev.hermeskotlin.ui.preview.BotSamples
import dev.hermeskotlin.ui.preview.LunaChatSamples
import dev.hermeskotlin.ui.preview.PreviewChatActions
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.VoiceChatState
import dev.hermeskotlin.ui.sessions.RowMenuItem
import org.jetbrains.skia.EncodedImageFormat
import kotlinx.coroutines.CoroutineExceptionHandler
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Luna's chat drawn on the desktop (jvm draws the desktop's chat; the phone's is LunaChatPhoneSnapshotsTest) to `shared/ui/build/magpie-snapshots/luna-chat-*.png` at 360×880 (2x) in
 * Night and Dawn: the Kyoto chat, a turn at work, a reply card with code and a table, an approval, the empty chat, the +
 * sheet, the ⋮ menu, a prompt's long-press menu, a bot's chat, and the composer with attachments over the keyboard.
 */
class LunaChatSnapshotsTest {

    private fun snapshot(name: String, scheme: ColorScheme, widthDp: Int = 360, heightDp: Int = 880, content: @Composable () -> Unit): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        // The chat scrolls its list from an effect, which an offscreen frame can run mid-layout; that throw is the
        // harness's, not the screen's.
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        val sceneThread = SceneThread()
        ImageComposeScene((widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale), coroutineContext = sceneThread + handler) {
            hermesTheme(AccentPalette.Gold, HermesLook.Default)(scheme) {
                CompositionLocalProvider(LocalLunaMotion provides false, LocalAccentPalette provides AccentPalette.Gold) {
                    SkyBackground(Modifier.fillMaxSize()) { content() }
                }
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

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)

    private fun both(name: String, heightDp: Int = 880, content: @Composable () -> Unit) {
        for ((mode, scheme) in modes) snapshot("luna-chat-$name-$mode", scheme, heightDp = heightDp, content = content)
    }

    @Test
    fun theKyotoChat() = both("kyoto") { Chat(LunaChatSamples.kyoto()) }

    @Test
    fun aTurnAtWork() = both("working") { Chat(LunaChatSamples.working()) }

    @Test
    fun aReplyCardCodeAndATable() = both("cards") { Chat(LunaChatSamples.cards()) }

    @Test
    fun anApproval() = both("approval") { Chat(LunaChatSamples.approval()) }

    @Test
    fun theEmptyChat() = both("empty") { Chat(ChatState(storedSessionId = "chat", historyLoaded = true, model = LunaChatSamples.MODEL), title = "New chat") }

    @Test
    fun thePlusSheet() = both("plus") {
        Box(Modifier.fillMaxSize()) {
            Chat(LunaChatSamples.kyoto())
            AttachSheet(visible = true, onDismiss = {}, picker = NoPicker)
        }
    }

    @Test
    fun theOptionsMenu() = both("menu") {
        Box(Modifier.fillMaxSize()) {
            Chat(LunaChatSamples.kyoto())
            // ChatMenu's own sheet, drawn without the sessions view model ChatMenu takes from Koin.
            dev.hermeskotlin.ui.sessions.SessionActionsSheet(
                session = dev.hermeskotlin.core.sessions.SessionSummary("chat", title = "Trip to Kyoto"),
                onDismiss = {}, onTogglePinned = {}, onRename = {}, onToggleArchived = {}, onDelete = {},
                onExport = {}, onCopyId = {}, onUsage = {}, onProcesses = {}, onCheckpoints = {}, onFind = {},
            )
        }
    }

    @Test
    fun aPromptsLongPressMenu() = both("longpress") {
        Box(Modifier.fillMaxSize()) {
            Chat(LunaChatSamples.kyoto())
            LunaPromptActions(onDismiss = {}, items = listOf(
                RowMenuItem("Reply", Lucide.MessageSquareReply) {},
                RowMenuItem("Copy", Lucide.Copy) {},
                RowMenuItem("Comment", Lucide.MessageSquare) {},
                RowMenuItem("Edit", Lucide.Pencil) {},
                RowMenuItem("Branch from here", Lucide.GitBranch) {},
            ))
        }
    }

    @Test
    fun aBotsChat() = both("bot") {
        val bot = BotSamples.ops
        ProvideReplySpeaker(ReplySpeaker(bot.label, bot, null)) {
            Chat(LunaChatSamples.botChat(), title = "Fix the pendant link", face = { DecodedBotAvatar(bot, null, size = 34.dp) })
        }
    }

    @Test
    fun theComposerWithAttachmentsOverTheKeyboard() = both("composer", heightDp = 560) {
        Chat(
            LunaChatSamples.kyoto(),
            actions = PreviewChatActions(text = "Can the hotel take a late check-in?"),
            attachments = listOf(
                OutgoingAttachment("a1", "kyoto-map.png", "image/png", ByteArray(0)),
                OutgoingAttachment("a2", "rail-pass.pdf", "application/pdf", ByteArray(0)),
            ),
            focus = 1,
        )
    }

    @Test
    fun theFlipsCoverScreen() {
        snapshot("luna-chat-cover-night", MoonlightNight, widthDp = 340, heightDp = 350) { Chat(LunaChatSamples.kyoto()) }
    }

    // ── What's drawn ────────────────────────────────────────────────────────────────────────────────────────────────

    @Composable
    private fun Chat(
        state: ChatState,
        title: String = "Trip to Kyoto",
        face: (@Composable () -> Unit)? = null,
        actions: PreviewChatActions = PreviewChatActions(),
        attachments: List<OutgoingAttachment> = emptyList(),
        focus: Int = 0,
    ) {
        ChatView(
            title = title, titleFace = face, state = state,
            picker = ModelPickerState(), connected = true,
            attachments = attachments, attachmentError = null, voiceChat = VoiceChatState(),
            dictation = DictationState(), suggestions = emptyList(), sprite = null,
            placeholder = "Message Hermes", notice = null, actions = actions,
            readUpTo = null, onReadLatest = null,
            onOpenSidebar = {}, onNewChat = {}, onOpenMenu = {}, onOpenModels = {},
            onAttach = {}, onDictate = {}, onVoiceChat = {}, onOpenPets = {}, onViewImage = {}, onNotice = {},
            place = "fixture.example", focusComposer = focus,
        )
    }

    private object NoPicker : AttachmentPicker {
        override fun pickPhotos() = Unit
        override fun takePhoto() = Unit
        override fun pickFiles() = Unit
    }
}
