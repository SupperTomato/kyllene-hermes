package dev.hermeskotlin.ui.chat

import android.content.ComponentName
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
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
import dev.hermeskotlin.ui.bots.DecodedBotAvatar
import dev.hermeskotlin.ui.preview.BotSamples
import dev.hermeskotlin.ui.preview.LunaChatSamples
import dev.hermeskotlin.ui.preview.PreviewChatActions
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.VoiceChatState
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertTrue

/**
 * Luna's chat as a phone draws it (the mockup's Chat phone), to `shared/ui/build/magpie-snapshots/luna-chat-phone-*.png`
 * at 360×880 dp (2x) in Night and Dawn: the Kyoto chat, a turn at work, a reply card with code and a table, an
 * approval, the empty chat, a bot's chat and the composer with attachments over the keyboard. The jvm test draws the
 * desktop's chat and the sheets.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h880dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LunaChatPhoneSnapshotsTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val scheme = mutableStateOf<ColorScheme>(MoonlightNight)

    /** Draws [content] once, then shoots it in Night and Dawn. */
    private fun both(name: String, heightDp: Int = 880, content: @Composable () -> Unit) {
        // Still: the clock only moves when told, so the moon's arc and the spinners keep one frame.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            hermesTheme(AccentPalette.Gold, HermesLook.Default)(scheme.value) {
                CompositionLocalProvider(LocalLunaMotion provides false, LocalAccentPalette provides AccentPalette.Gold) {
                    Box(Modifier.size(360.dp, heightDp.dp).testTag(TAG)) {
                        SkyBackground(Modifier.size(360.dp, heightDp.dp)) { content() }
                    }
                }
            }
        }
        for ((mode, colors) in listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)) {
            compose.runOnUiThread { scheme.value = colors }
            compose.mainClock.advanceTimeBy(2_000)
            val out = File("build/magpie-snapshots/luna-chat-phone-$name-$mode.png").absoluteFile
            out.parentFile.mkdirs()
            val bitmap = compose.onNodeWithTag(TAG).captureToImage().asAndroidBitmap()
            out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(out.length() > 1000, "nothing drawn to $out")
        }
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
    fun theEmptyChat() = both("empty") {
        Chat(ChatState(storedSessionId = "chat", historyLoaded = true, model = LunaChatSamples.MODEL), title = "New chat")
    }

    @Test
    fun aBotsChat() = both("bot") {
        val bot = BotSamples.ops
        ProvideReplySpeaker(ReplySpeaker(bot.label, bot, null)) {
            Chat(LunaChatSamples.botChat(), title = "Fix the pendant link", face = { DecodedBotAvatar(bot, null, size = 34.dp) })
        }
    }

    /** The keyboard takes the lower part of the screen: the chat gets what's left. */
    @Test
    fun theComposerWithAttachmentsOverTheKeyboard() = both("composer", heightDp = 540) {
        Chat(
            LunaChatSamples.kyoto(),
            actions = PreviewChatActions(text = "Can the hotel take a late check-in?"),
            attachments = listOf(
                OutgoingAttachment("a1", "kyoto-map.png", "image/png", ByteArray(0)),
                OutgoingAttachment("a2", "rail-pass.pdf", "application/pdf", ByteArray(0)),
            ),
        )
    }

    @Composable
    private fun Chat(
        state: ChatState,
        title: String = "Trip to Kyoto",
        face: (@Composable () -> Unit)? = null,
        actions: PreviewChatActions = PreviewChatActions(),
        attachments: List<OutgoingAttachment> = emptyList(),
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
            place = "fixture.example",
        )
    }

    private class RegisterHostActivity : TestRule {
        override fun apply(base: Statement, description: Description): Statement = object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
                base.evaluate()
            }
        }
    }

    private companion object {
        const val TAG = "luna-chat"
    }
}
