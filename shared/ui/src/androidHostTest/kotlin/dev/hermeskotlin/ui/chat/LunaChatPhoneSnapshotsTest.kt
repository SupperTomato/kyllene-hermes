package dev.hermeskotlin.ui.chat

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Insets
import android.os.Bundle
import android.view.View
import android.view.Window
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets as ComposeInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.ui.AdaptiveWindow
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
import dev.hermeskotlin.ui.sessions.SessionActionsSheet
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Luna's chat as a phone draws it (the mockup's Chat phone), to `shared/ui/build/magpie-snapshots/luna-chat-phone-*.png`
 * at 360×880 dp (2x) in Night and Dawn: the Kyoto chat, a turn at work, a reply card with code and a table, an
 * approval, the empty chat, a bot's chat, the three action sheets, and the composer with attachments above a synthetic
 * IME inset. Cover and wide snapshots exercise the adaptive layout with synthetic window sizes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h880dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LunaChatPhoneSnapshotsTest {
    // The v2 rule queues effects on a StandardTestDispatcher, as the main thread does in the app. The v1 rule's
    // unconfined dispatcher resumed a coroutine on whichever thread woke it: reply Markdown parses on
    // Dispatchers.Default, and the chat's follow-the-end collector then called scrollToItem, which measures, on that
    // worker while the main thread was laying the same view out ("performMeasureAndLayout called during measure layout").
    private val compose = createAndroidComposeRule<LunaChatSnapshotActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(RegisterHostActivity()).around(compose)

    private val scheme = mutableStateOf<ColorScheme>(MoonlightNight)

    /** Draws [content] once, then shoots it in Night and Dawn. */
    private fun both(
        name: String,
        fontScale: Float = 1f,
        keyboardUp: Boolean = false,
        widthDp: Int = 360,
        heightDp: Int = 880,
        menu: Boolean = false,
        prepareCapture: (() -> Unit)? = null,
        checkLayout: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        val activity = compose.activity
        assertFalse(activity.window.hasFeature(Window.FEATURE_ACTION_BAR), "The host must have no action bar")
        lateinit var view: View
        var seenInsets = 0 to 0
        // Keep the captures still while allowing the modal's enter transition to settle across window layouts.
        compose.mainClock.autoAdvance = menu
        compose.setContent {
            val host = LocalView.current
            val density = LocalDensity.current
            val statusPx = ComposeInsets.statusBars.getTop(density)
            val imePx = ComposeInsets.ime.getBottom(density)
            SideEffect {
                view = host
                seenInsets = statusPx to imePx
            }
            hermesTheme(AccentPalette.Gold, HermesLook.Default)(scheme.value) {
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale),
                    LocalLunaMotion provides false,
                    LocalAccentPalette provides AccentPalette.Gold,
                ) {
                    Box(Modifier.fillMaxSize().testTag(TAG)) {
                        SkyBackground(Modifier.fillMaxSize()) { AdaptiveWindow(compactCover = true, content = content) }
                    }
                }
            }
        }
        settle()
        val (insets, visibleHeight) = compose.runOnIdle {
            val density = view.resources.displayMetrics.density
            val origin = IntArray(2).apply { view.getLocationInWindow(this) }
            val rootInsets = view.rootWindowInsets ?: WindowInsets.CONSUMED
            val status = rootInsets.getInsets(WindowInsets.Type.statusBars()).top
            val appliedStatus = status.takeIf { it > 0 } ?: (24 * density).toInt()
            val navigation = rootInsets.getInsets(WindowInsets.Type.navigationBars()).bottom
            val keyboard = if (keyboardUp) (IME_HEIGHT_DP * density).toInt() else 0
            // Robolectric can deliver zero system insets. Keep a status-bar area in that case, and drive the chat's
            // own imePadding when the test asks for a keyboard-sized viewport.
            view.dispatchApplyWindowInsets(
                WindowInsets.Builder(rootInsets)
                    .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, appliedStatus, 0, 0))
                    .setVisible(WindowInsets.Type.statusBars(), true)
                    .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboard))
                    .setVisible(WindowInsets.Type.ime(), keyboardUp)
                    .build(),
            )
            println("Luna $name: content origin=${origin.toList()} size=${view.width}x${view.height}px " +
                "density=$density status=${status}px applied=${appliedStatus}px nav=${navigation}px ime=${keyboard}px")
            assertEquals(listOf(0, 0), origin.toList(), "Edge-to-edge content origin")
            assertEquals((widthDp * density).toInt(), view.width, "Content width")
            assertEquals((heightDp * density).toInt(), view.height, "Content height")
            (appliedStatus to keyboard) to (view.height - keyboard)
        }
        settle()
        assertEquals(insets, compose.runOnIdle { seenInsets }, "Compose must see the status and IME insets")
        if (prepareCapture != null) {
            prepareCapture()
        }
        for ((mode, colors) in listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)) {
            compose.runOnUiThread { scheme.value = colors }
            settle()
            val out = File("build/magpie-snapshots/luna-chat-phone-$name-$mode.png").absoluteFile
            out.parentFile.mkdirs()
            val modal = isDialog() or isPopup()
            val root = if (compose.onAllNodes(modal).fetchSemanticsNodes().isNotEmpty()) {
                compose.onNode(modal)
            } else compose.onNodeWithTag(TAG)
            val bitmap = root.captureToImage().asAndroidBitmap()
            val visible = if (keyboardUp) Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, visibleHeight) else bitmap
            out.outputStream().use { visible.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(out.length() > 1000, "nothing drawn to $out")
            checkLayout()
        }
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
    }

    @Test
    fun theKyotoChat() = both("kyoto", checkLayout = { checkKyotoOpening("Trip to Kyoto") }) { Chat(LunaChatSamples.kyoto()) }

    @Test
    fun theKyotoChatAtLargeText() = both(
        "kyoto-large-text", fontScale = 1.3f,
        prepareCapture = ::scrollToFirstPrompt, checkLayout = { checkKyotoOpening(LONG_TITLE) },
    ) {
        Chat(LunaChatSamples.kyoto(), title = LONG_TITLE)
    }

    @Test
    fun theFirstPromptAboveTheKeyboardAtLargeText() = both(
        "first-prompt-large-text", fontScale = 1.3f, keyboardUp = true,
        prepareCapture = ::scrollToFirstPrompt, checkLayout = { checkKyotoOpening(LONG_TITLE) },
    ) {
        Chat(LunaChatSamples.kyoto(), title = LONG_TITLE)
    }

    private fun scrollToFirstPrompt() {
        // Chat opens at the newest content. At large text the Kyoto exchange needs scrolling to see its start.
        compose.onNode(hasScrollToIndexAction()).performTouchInput {
            repeat(3) { swipeDown(startY = height * 0.27f, endY = height * 0.78f, durationMillis = 400) }
        }
    }

    private fun checkKyotoOpening(title: String) {
        val headerBottom = checkHeader(title, "Opus 5.5")
        val prompt = firstPrompt().assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(prompt.top >= headerBottom + 14.dp, "First prompt $prompt must clear the header and its fade at $headerBottom")
        assertFalse(firstPrompt().textLayout().hasVisualOverflow, "The first prompt must fit in its bubble")
        println("Luna first prompt: $prompt")
    }

    @Test
    fun aTurnAtWork() = both("working") { Chat(LunaChatSamples.working()) }

    @Test
    fun aTurnAtWorkAtLargeText() = both(
        "working-large-text", fontScale = 1.3f, checkLayout = { checkHeader(LONG_TITLE, "Opus 5.5", working = true) },
    ) {
        Chat(LunaChatSamples.working().copy(model = LONG_MODEL), title = LONG_TITLE)
    }

    private fun checkHeader(title: String, model: String, working: Boolean = false): Dp {
        val options = compose.onNodeWithContentDescription("Chat options").assertIsDisplayed().getUnclippedBoundsInRoot()
        val newChat = compose.onNodeWithContentDescription("New chat").assertIsDisplayed().getUnclippedBoundsInRoot()
        val titleNode = compose.onNodeWithText(title, useUnmergedTree = true).assertIsDisplayed()
        val modelNode = compose.onNodeWithText(model, substring = working, useUnmergedTree = true).assertIsDisplayed()
        val heading = titleNode.getUnclippedBoundsInRoot()
        val subtitle = modelNode.getUnclippedBoundsInRoot()
        assertTrue(heading.right <= newChat.left && subtitle.right <= newChat.left, "Header $heading $subtitle overlaps actions $newChat $options")
        assertTrue(heading.bottom <= subtitle.top, "Title $heading overlaps subtitle $subtitle")
        assertTrue(newChat.right <= options.left && options.top >= 24.dp, "Actions $newChat $options must clear each other and the status bar")
        val titleLayout = titleNode.textLayout()
        val subtitleLayout = modelNode.textLayout()
        assertEquals(1, titleLayout.lineCount)
        assertEquals(1, subtitleLayout.lineCount)
        assertEquals(title == LONG_TITLE, titleLayout.isLineEllipsized(0), "Only the intentionally long title should ellipsize")
        assertEquals(working, subtitleLayout.isLineEllipsized(0), "Only the intentionally long working subtitle should ellipsize")
        println("Luna header: title=$heading subtitle=$subtitle new=$newChat options=$options " +
            "visibleTitle=${titleLayout.getLineEnd(0, visibleEnd = true)} visibleSubtitle=${subtitleLayout.getLineEnd(0, visibleEnd = true)}")
        return maxOf(options.bottom, subtitle.bottom)
    }

    private fun firstPrompt() = compose.onNodeWithText("Plan two easy days", substring = true, useUnmergedTree = true)

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    private fun TextLayoutResult.hasEllipsis(): Boolean = (0 until lineCount).any(::isLineEllipsized)

    @Test
    fun aReplyCardCodeAndATable() = both("cards") { Chat(LunaChatSamples.cards()) }

    @Test
    fun anApproval() = both("approval", checkLayout = ::checkApproval) { Chat(LunaChatSamples.approval()) }

    @Test
    fun anApprovalAtLargeText() = both("approval-large-text", fontScale = 1.3f, checkLayout = ::checkApproval) {
        Chat(LunaChatSamples.approval())
    }

    private fun checkApproval() {
        for (label in listOf("Delete the build folder", "Deny", "Allow once", "Allow for this chat", "Always allow")) {
            val node = compose.onNodeWithText(label, substring = label == "Delete the build folder", useUnmergedTree = true).assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(bounds.left >= 0.dp && bounds.right <= 360.dp && bounds.bottom <= 880.dp, "$label must fit: $bounds")
            assertFalse(node.textLayout().hasEllipsis(), "Approval text must fit: $label")
            println("Luna approval: $label $bounds")
        }
    }

    @Test
    fun theEmptyChat() = both("empty") {
        Chat(ChatState(storedSessionId = "chat", historyLoaded = true, model = LunaChatSamples.MODEL), title = "New chat")
    }

    @Test
    fun thePlusSheet() = both(
        "plus", menu = true, checkLayout = { checkMenu("Add to message", "Photos", "Camera", "Files") },
    ) {
        Chat(LunaChatSamples.kyoto())
        AttachSheet(visible = true, onDismiss = {}, picker = NoPicker)
    }

    @Test
    fun theOptionsMenu() = both(
        "menu", menu = true, checkLayout = { checkMenu("Find in chat", "Usage and cost", "Delete") },
    ) {
        Chat(LunaChatSamples.kyoto())
        // ChatMenu uses this sheet for its rows. Stub the callbacks to avoid a sessions view model or gateway.
        SessionActionsSheet(
            session = SessionSummary("chat", title = "Trip to Kyoto"),
            onDismiss = {}, onTogglePinned = {}, onRename = {}, onToggleArchived = {}, onDelete = {},
            onExport = {}, onCopyId = {}, onUsage = {}, onProcesses = {}, onCheckpoints = {}, onFind = {},
        )
    }

    @Test
    fun aPromptsLongPressMenu() = both(
        "longpress", menu = true,
        prepareCapture = {
            compose.onNodeWithText("Plan two easy days", substring = true)
                .performSemanticsAction(SemanticsActions.OnLongClick) { it() }
        },
        checkLayout = { checkMenu("Message actions", "Copy", "Edit last prompt", "Branch from here") },
    ) {
        Chat(LunaChatSamples.kyoto())
    }

    private fun checkMenu(vararg labels: String) {
        for (label in labels) compose.onNodeWithText(label).assertIsDisplayed()
    }

    @Test
    fun aBotsChat() = both("bot") {
        val bot = BotSamples.ops
        ProvideReplySpeaker(ReplySpeaker(bot.label, bot, null)) {
            Chat(LunaChatSamples.botChat(), title = "Fix the pendant link", face = { DecodedBotAvatar(bot, null, size = 34.dp) })
        }
    }

    @Test
    @Config(qualifiers = "w340dp-h350dp-xhdpi")
    fun aCompactCoverSizedWindow() = both(
        "cover", widthDp = 340, heightDp = 350, checkLayout = ::checkBasicControls,
    ) {
        Chat(LunaChatSamples.kyoto())
    }

    @Test
    @Config(qualifiers = "w880dp-h600dp-land-xhdpi")
    fun aWideWindow() = both(
        "wide", widthDp = 880, heightDp = 600, checkLayout = ::checkBasicControls,
    ) {
        Chat(LunaChatSamples.kyoto())
    }

    private fun checkBasicControls() {
        val options = compose.onNodeWithContentDescription("Chat options").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val composer = compose.onNode(hasSetTextAction()).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val window = compose.onNodeWithTag(TAG).fetchSemanticsNode().boundsInRoot
        assertTrue(options.bottom < composer.top, "Header $options and composer $composer must stay apart")
        assertTrue(options.right <= window.right && composer.left >= window.left && composer.bottom <= window.bottom)
    }

    /** The 540 dp viewport comes from a synthetic IME inset. */
    @Test
    fun theComposerWithAttachmentsOverTheKeyboard() = both("composer", keyboardUp = true, checkLayout = ::checkComposer) {
        DraftWithAttachments()
    }

    @Test
    fun theComposerWithAttachmentsAtLargeText() {
        both("composer-large-text", fontScale = 1.3f, keyboardUp = true, checkLayout = ::checkComposer) {
            DraftWithAttachments()
        }
        // At large text the second chip's remove button can extend beyond the scrollable tray.
        compose.mainClock.autoAdvance = true
        val remove = compose.onNodeWithContentDescription("Remove rail-pass.pdf").performScrollTo().assertIsDisplayed()
        val node = remove.fetchSemanticsNode()
        assertTrue(node.boundsInRoot.width >= node.size.width - 1, "The whole remove button must be reachable")
    }

    private fun checkComposer() {
        val draftNode = compose.onNodeWithText(DRAFT).assertIsDisplayed()
        val draft = draftNode.getUnclippedBoundsInRoot()
        val send = compose.onNodeWithContentDescription("Send").assertIsDisplayed().getUnclippedBoundsInRoot()
        for (name in listOf("kyoto-map.png", "rail-pass.pdf")) {
            val node = compose.onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed()
            val chip = node.getUnclippedBoundsInRoot()
            assertTrue(chip.left >= 0.dp && chip.right <= 360.dp && chip.bottom < draft.top, "Attachment $name $chip must fit above $draft")
            assertFalse(node.textLayout().hasEllipsis(), "Attachment filename must fit: $name")
            val label = node.fetchSemanticsNode()
            assertTrue(label.boundsInRoot.width >= label.size.width - 1, "Attachment filename must be fully visible: $name")
            println("Luna attachment: $name $chip")
        }
        assertTrue(draft.right <= send.left && send.right <= 360.dp, "Draft $draft and send $send must fit side by side")
        assertTrue(draft.bottom <= 540.dp && send.bottom <= 540.dp, "Draft $draft and send $send must clear the IME")
        assertFalse(draftNode.textLayout().hasEllipsis(), "Draft must fit in the composer")
        println("Luna composer: draft=$draft send=$send")
    }

    @Composable
    private fun DraftWithAttachments() {
        Chat(
            LunaChatSamples.kyoto(),
            actions = PreviewChatActions(text = DRAFT),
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

    private object NoPicker : AttachmentPicker {
        override fun pickPhotos() = Unit
        override fun takePhoto() = Unit
        override fun pickFiles() = Unit
    }

    private class RegisterHostActivity : TestRule {
        override fun apply(base: Statement, description: Description): Statement = object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, LunaChatSnapshotActivity::class.java.name))
                base.evaluate()
            }
        }
    }

    private companion object {
        const val TAG = "luna-chat"
        const val LONG_TITLE = "Trip to Kyoto and Nara with a very long itinerary title"
        const val LONG_MODEL = "claude-opus-5-5-with-a-long-provider-model-variant"
        const val DRAFT = "Can the hotel take a late check-in?"
        const val IME_HEIGHT_DP = 340
    }
}

/** Mirrors the app's no-action-bar parent and edge-to-edge window without launching the app. */
class LunaChatSnapshotActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
    }
}
