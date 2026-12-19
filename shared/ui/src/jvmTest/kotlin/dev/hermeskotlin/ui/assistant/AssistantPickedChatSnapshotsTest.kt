package dev.hermeskotlin.ui.assistant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.preview.PreviewAssistantActions
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The assistant panel on a chat picked for it (upstream #418), drawn to `shared/ui/build/magpie-snapshots/port4-gl-*.png`
 * in Night and Dawn at phone width and the cover screen's 340×350: the picked chat gone on the gateway, and a later
 * call-up in a picked chat offering that call-up's screen. All invented.
 */
class AssistantPickedChatSnapshotsTest {

    private fun snapshot(name: String, scheme: ColorScheme, widthDp: Int = 360, heightDp: Int = 880, content: @Composable () -> Unit): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        val sceneThread = SceneThread()
        ImageComposeScene(
            (widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale, 1f),
            coroutineContext = sceneThread + handler,
        ) {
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

    @Composable
    private fun Panel(state: AssistantCardState) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(24.dp)) { SectionLabel("Calendar") }
            AssistantBackdrop(onClose = {}) {
                AssistantCard(
                    state = state,
                    actions = PreviewAssistantActions,
                    microphoneAllowed = true,
                    onOpenLuna = {},
                    onSignIn = {},
                    onAllowMicrophone = {},
                    onOpenScreenSettings = {},
                    onClose = {},
                )
            }
        }
    }

    private val calendar = ScreenCapture(app = "Calendar", items = listOf("Thursday", "Dentist 09:30", "Team sync 11:00").map { ScreenItem(it) })

    private val errands = ChatState(
        messages = listOf(
            ChatMessage.User("u1", "Add oat milk to the list"),
            ChatMessage.Assistant(key = "a1", text = "Added **oat milk** to your errands."),
        ),
    )

    @Test
    fun aPickedChatGoneAndALaterCallUpOfferingItsScreen() {
        for ((mode, scheme) in listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)) {
            for ((size, w, h) in listOf(Triple("phone", 360, 880), Triple("cover", 340, 350))) {
                snapshot("port4-gl-assistant-chat-gone-$size-$mode", scheme, w, h) {
                    Panel(AssistantCardState(AssistantPhase.Ready, connected = true, screen = calendar, targetUnavailable = true))
                }
                snapshot("port4-gl-assistant-picked-screen-$size-$mode", scheme, w, h) {
                    Panel(AssistantCardState(AssistantPhase.Ready, chat = errands, connected = true, screen = calendar, includeScreen = true, screenOffered = true))
                }
            }
        }
    }
}
