package dev.hermeskotlin.ui.luna

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.models.PickerScope
import dev.hermeskotlin.core.phone.AgentScreens
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.chat.*
import dev.hermeskotlin.ui.preview.*
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.VoiceChatState
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The chat's sheets, panels and viewers in Luna's look, drawn to `shared/ui/build/magpie-snapshots/luna-sheets-*.png`
 * at 360×880 (2x) in Night and Dawn, to compare with the mockup's sheet pattern (its Menu phone) and Settings' rows.
 * Every scene uses the invented sample data in preview/.
 */
class LunaChatSheetsSnapshotsTest {

    private fun snapshot(name: String, scheme: ColorScheme, heightDp: Int = 880, content: @Composable () -> Unit): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        ImageComposeScene((360 * scale).toInt(), (heightDp * scale).toInt(), Density(scale), coroutineContext = Dispatchers.Unconfined + handler) {
            hermesTheme(AccentPalette.Gold, HermesLook.Default)(scheme) {
                val settings = AppSettings(showPet = false, starredModels = PageSamples.starredModels, recentModels = PageSamples.recentModels)
                CompositionLocalProvider(
                    LocalLunaMotion provides false, LocalAccentPalette provides AccentPalette.Gold, LocalAppSettings provides settings,
                    LocalLunaSheetInline provides true,
                ) {
                    SkyBackground(Modifier.fillMaxSize()) { content() }
                }
            }
        }.use { scene ->
            var image = scene.render(0)
            // Long enough for an approval to arm (700ms), so its answers draw as they will be tapped.
            for (frame in 1..12) {
                Thread.sleep(90)
                image = scene.render(frame * 100_000_000L)
            }
            out.writeBytes(requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
        }
        errors.firstOrNull { "during measure layout" !in it.message.orEmpty() }?.let { throw it }
        assertTrue(out.length() > 1000, "nothing drawn to $out")
        return out
    }

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)

    private fun each(name: String, content: @Composable () -> Unit) {
        for ((mode, scheme) in modes) snapshot("luna-sheets-$name-$mode", scheme, content = content)
    }

    @Test
    fun theModelPicker() {
        each("models") { OverChat { Models() } }
        each("models-all") { OverChat { Models(scope = PickerScope.All) } }
        each("models-quick") { OverChat { Models(quick = true, state = ChatState(reasoningEffort = "medium", fast = true)) } }
    }

    @Test
    fun processesUsageAndCheckpoints() {
        each("processes") { OverChat { ProcessesSheetView(visible = true, state = PageSamples.processes, onKill = {}, onDismiss = {}, initiallyExpanded = "proc_1") } }
        each("usage") { OverChat { UsageSheetView(visible = true, state = PageSamples.usage, live = PageSamples.liveUsage, onDismiss = {}) } }
        each("checkpoints") {
            OverChat {
                CheckpointsSheetView(
                    visible = true, state = PageSamples.checkpoints, onDiff = {}, onRestore = {}, running = false, onDismiss = {},
                    initiallyExpanded = "9f2c1ab47e0d55aa",
                )
            }
        }
    }

    @Test
    fun sessionControlsAndSharing() {
        each("goal") { OverChat { SessionControlSheetView(visible = true, control = PageSamples.control, busy = null, error = null, onAction = { _, _, _ -> }, onDismiss = {}) } }
        each("share") { OverChat { ShareTargetSheet(visible = true, chats = ChatSamples.sessions(), loading = false, onPick = {}, onNewChat = {}, onDismiss = {}) } }
        each("share-loading") { OverChat { ShareTargetSheet(visible = true, chats = emptyList(), loading = true, onPick = {}, onNewChat = {}, onDismiss = {}) } }
    }

    @Test
    fun panelsInTheChat() {
        each("approval") { Chat(ChatSamples.approval) }
        each("working") { Chat(ChatSamples.working) }
        each("subagents") { Chat(ChatSamples.subagents) }
        each("goal-strip") { Chat(ChatSamples.reply.copy(control = PageSamples.control)) }
        each("clips") { Chat(ChatSamples.clips, clips = true) }
        each("review-comments") { Chat(ChatSamples.reply, showComments = true) }
        each("agent-screen") {
            CompositionLocalProvider(
                LocalAgentScreens provides AgentScreenContext(
                    live = listOf(AgentScreens.Live(null, setOf(ChatSamples.SCREEN_SURFACE))),
                    onShown = { _, _, _ -> },
                    onAnswer = { _, _, _, _ -> true },
                    onFail = { _, _, _, _ -> },
                ),
            ) { Chat(ChatSamples.agentScreen) }
        }
    }

    @Test
    fun filesAndDiffs() {
        for (scene in listOf(PreviewScene.FileMarkdown, PreviewScene.FileCode, PreviewScene.FileTable, PreviewScene.FileMissing)) {
            each("file-${scene.name.removePrefix("File").lowercase()}") {
                val (file, load) = FileSamples.of(scene)
                FileViewerPage(file, onDismiss = {}, load = { load }, download = { FileDownload.Failed("") }, preset = load)
            }
        }
        each("file-pdf") {
            FileViewerPage(
                FileSamples.pdfFile,
                onDismiss = {},
                load = { FileLoad.Failed("") },
                download = { FileDownload.Ready(FileSamples.pdf) },
            )
        }
        each("diff") { Box(Modifier.fillMaxSize()) { DiffView(SAMPLE_DIFF, title = "Changes") } }
    }

    @Test
    fun emptyLoadingAndErrorStates() {
        each("models-loading") { OverChat { Models(picker = ModelPickerState(loading = true)) } }
        each("models-error") { OverChat { Models(picker = ModelPickerState(error = "The gateway didn't answer.")) } }
        each("processes-empty") { OverChat { ProcessesSheetView(visible = true, state = ProcessesState(processes = emptyList(), subagents = emptyList()), onKill = {}, onDismiss = {}) } }
        each("processes-loading") { OverChat { ProcessesSheetView(visible = true, state = ProcessesState(), onKill = {}, onDismiss = {}) } }
        each("checkpoints-empty") {
            OverChat {
                CheckpointsSheetView(
                    visible = true, state = CheckpointsState(list = dev.hermeskotlin.core.chat.Checkpoints(enabled = true, checkpoints = emptyList())),
                    onDiff = {}, onRestore = {}, running = false, onDismiss = {},
                )
            }
        }
        each("usage-loading") { OverChat { UsageSheetView(visible = true, state = UsageSheetState(loading = true), live = null, onDismiss = {}) } }
    }

    @Composable
    private fun Models(
        quick: Boolean = false,
        scope: PickerScope? = null,
        state: ChatState = ChatState(),
        picker: ModelPickerState = ModelPickerState(catalog = PageSamples.modelCatalog),
    ) {
        ModelSheet(
            visible = true, onDismiss = {}, state = state, picker = picker,
            onRefresh = {}, onSelectModel = {}, onSelectEffort = {}, onFast = {}, onSettings = {},
            quickPicker = quick, initialScope = scope,
        )
    }

    @Composable
    private fun OverChat(sheet: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize()) {
            Chat(ChatSamples.reply)
            sheet()
        }
    }

    @Composable
    private fun Chat(state: ChatState, clips: Boolean = false, showComments: Boolean = false) {
        ChatView(
            title = state.title ?: "Trip to Kyoto", state = state,
            picker = ModelPickerState(), connected = true,
            attachments = emptyList(), attachmentError = null, voiceChat = VoiceChatState(),
            dictation = DictationState(), suggestions = emptyList(), sprite = null,
            placeholder = "Message Hermes", notice = null, actions = PreviewChatActions(clips = clips),
            comments = if (showComments) ChatSamples.comments() else emptyList(),
            readUpTo = null, onReadLatest = null,
            onOpenSidebar = {}, onNewChat = null, onOpenMenu = null, onOpenModels = {},
            onAttach = {}, onDictate = {}, onVoiceChat = {}, onOpenPets = {}, onViewImage = {}, onNotice = {},
            loadSubagentTranscript = { id, _ -> ChatSamples.subagentTranscript(id) },
        )
    }

    private companion object {
        val SAMPLE_DIFF = """
            diff --git a/notes/kyoto.md b/notes/kyoto.md
            index 3b1c2a0..9f2c1ab 100644
            --- a/notes/kyoto.md
            +++ b/notes/kyoto.md
            @@ -1,8 +1,9 @@
             # Two easy days in Kyoto

            -Day 1: Kinkaku-ji, Ryōan-ji, Nishiki market
            +Day 1: Fushimi Inari at 8, Tōfuku-ji, Gion at dusk
             Day 2: Bamboo grove, Tenryū-ji, riverside tea

            -Dinner: anywhere near the station
            +Dinner: a small ramen shop near Shijō (10 min from Gion)
            +Budget: about 9,000 yen a day each
             Getting there: JR Special Rapid from Osaka, about 30 minutes
        """.trimIndent()
    }
}
