package dev.hermeskotlin.ui.luna

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.files.GatewayFolders
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.models.PickerScope
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.phone.AgentScreens
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.chat.*
import dev.hermeskotlin.ui.preview.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.VoiceChatState
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.time.TimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The chat's sheets, panels and viewers in Luna's look, drawn to `shared/ui/build/magpie-snapshots/luna-sheets-*.png`
 * at 360×880 (2x) in Night and Dawn, to compare with the mockup's sheet pattern (its Menu phone) and Settings' rows.
 * Every scene uses the invented sample data in preview/.
 */
class LunaChatSheetsSnapshotsTest {

    private fun snapshot(
        name: String,
        scheme: ColorScheme,
        readyToCapture: ((Image) -> Boolean)? = null,
        content: @Composable () -> Unit,
    ): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        val sceneThread = SceneThread()
        ImageComposeScene((360 * scale).toInt(), (880 * scale).toInt(), Density(scale), coroutineContext = sceneThread + handler) {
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
            val started = TimeSource.Monotonic.markNow()
            var frame = 0L
            while (true) {
                val captured = sceneThread.render(scene, frame * 100_000_000L).use { image ->
                    // Let approval buttons arm in the ordinary captures (700 ms).
                    val ready = readyToCapture?.invoke(image) ?: (frame >= 12)
                    if (ready) requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { out.writeBytes(it.bytes) }
                    ready
                }
                if (captured) break
                assertTrue(started.elapsedNow().inWholeMilliseconds < 12_000, "$name did not draw its expected content within 12 seconds")
                Thread.sleep(90)
                frame++
            }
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
    fun commandTranscriptAndSubagentInspector() {
        val reply = ChatSamples.reply.messages.filterIsInstance<ChatMessage.Assistant>().single()
        each("command-transcript") {
            OverChat { CommandTranscriptSheet(visible = true, reply = reply, onDismiss = {}) }
        }
        val sample = ChatSamples.subagents
        val delegation = sample.messages.filterIsInstance<ChatMessage.Assistant>().single()
        val selected = requireNotNull(selectedDelegationRow(sample.messages, sample.subagents, delegation.key, "child:s1"))
        each("subagent-inspector") {
            SubagentInspector(
                selected = selected,
                runtimeId = "sample-session",
                load = { id, _ -> ChatSamples.subagentTranscript(id) },
                onStop = {},
                onDismiss = {},
                desktop = false,
                modifier = Modifier.fillMaxSize().background(Theme[colors][background]),
            )
        }
    }

    @Test
    fun projectFolderBrowser() = runBlocking {
        val root = "/opt/data/trip"
        val gateway = GatewayUrl.parse("https://fixture.example")
        val engine = MockEngine { request ->
            check(request.url.encodedPath == "/api/fs/list" && request.url.parameters["path"] == root)
            respond(
                """{"entries":[
                    {"name":"receipts","path":"$root/receipts","isDirectory":true},
                    {"name":"routes","path":"$root/routes","isDirectory":true},
                    {"name":"trip-budget.pdf","path":"$root/trip-budget.pdf","isDirectory":false},
                    {"name":"fuel-log.csv","path":"$root/fuel-log.csv","isDirectory":false}
                ]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        try {
            val client = createHttpClient(engine)
            try {
                val state = FolderBrowserState(GatewayFolders(client), gateway, null, root, root, this)
                withTimeout(5_000) {
                    while (state.contents == null) delay(25)
                }
                assertEquals(listOf("receipts", "routes", "fuel-log.csv", "trip-budget.pdf"), state.contents?.entries?.map { it.name })
                each("folder-browser") {
                    FolderPageFrame {
                        SubpageHeader("Trip files", onBack = {}, subtitle = relativeTo(root, state.dir))
                        FolderList(state, showFiles = true, onFile = {}, modifier = Modifier.weight(1f).fillMaxWidth())
                    }
                }
            } finally {
                client.close()
            }
        } finally {
            engine.close()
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
        each("diff") { Box(Modifier.fillMaxSize()) { DiffView(SAMPLE_DIFF, title = "Changes") } }
    }

    @Test
    fun pdfViewerDrawsBothPages() {
        for ((mode, scheme) in modes) {
            snapshot("luna-sheets-file-pdf-$mode", scheme, readyToCapture = ::showsTripBudgetPages) {
                FileViewerPage(
                    FileSamples.pdfFile,
                    onDismiss = {},
                    load = { error("The viewer downloads PDFs whole") },
                    download = { FileDownload.Ready(FileSamples.pdf) },
                )
            }
        }
    }

    private fun showsTripBudgetPages(image: Image): Boolean {
        val bitmap = image.toComposeImageBitmap()
        // Interior crops around the fixture's "Trip budget" and "Fuel log" headings at 2x.
        // Both must contain dark ink on white paper, so the header and unloaded sheets can't pass.
        return listOf(190, 1040).all { top ->
            val pixels = bitmap.toPixelMap(startX = 70, startY = top, width = 190, height = 70)
            var paper = 0
            var ink = 0
            for (y in 0 until pixels.height) {
                for (x in 0 until pixels.width) {
                    val pixel = pixels[x, y]
                    if (minOf(pixel.red, pixel.green, pixel.blue) > 0.95f) paper++
                    if (maxOf(pixel.red, pixel.green, pixel.blue) < 0.4f) ink++
                }
            }
            paper > pixels.width * pixels.height / 2 && ink > 100
        }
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
