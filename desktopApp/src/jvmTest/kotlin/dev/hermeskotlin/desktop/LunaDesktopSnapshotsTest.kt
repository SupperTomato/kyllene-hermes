package dev.hermeskotlin.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Luna's desktop chrome drawn to `desktopApp/build/magpie-snapshots/luna-desktop-*.png` (2x) in Night and Dawn, to compare
 * with the mockup (luna-moonlight.html): a chat window's title bar, the quick entry over the desktop, and About.
 */
class LunaDesktopSnapshotsTest {

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)

    private fun snapshot(name: String, scheme: ColorScheme, widthDp: Int, heightDp: Int, content: @Composable () -> Unit): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        try {
            val sceneThread = SceneThread()
            ImageComposeScene((widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale), coroutineContext = sceneThread + handler) {
                hermesTheme(AccentPalette.Gold, HermesLook.Default)(scheme) {
                    // Still: one frame of each animation, the same every run.
                    CompositionLocalProvider(LocalLunaMotion provides false, LocalDesktopLayout provides true) { content() }
                }
            }.use { scene ->
                var image = sceneThread.render(scene, 0)
                for (frame in 1..10) {
                    Thread.sleep(60)
                    image = sceneThread.render(scene, frame * 100_000_000L)
                }
                out.writeBytes(requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
            }
        } finally {
            Locale.setDefault(previous)
        }
        errors.firstOrNull()?.let { throw it }
        assertTrue(out.length() > 1000, "nothing drawn to $out")
        return out
    }

    @Test
    fun aChatWindowsTitleBar() = modes.forEach { (mode, scheme) ->
        snapshot("luna-desktop-titlebar-$mode", scheme, 720, 40) {
            val dark = Theme[colors][background].luminance() < 0.5f
            Column(Modifier.fillMaxSize().skyBackground()) {
                // The system's window buttons take 76dp at the left on a Mac; the strip starts after them.
                LunaTitleStrip(rememberVectorPainter(lunaCrescent(dark)), "Weekend in Kyoto", start = 76.dp)
            }
        }
    }

    @Test
    fun theQuickEntryOverTheDesktop() = modes.forEach { (mode, scheme) ->
        snapshot("luna-desktop-quick-entry-$mode", scheme, 708, 220) {
            Box(Modifier.fillMaxSize().skyBackground().padding(24.dp)) {
                QuickEntryContent(
                    text = TextFieldState("Plan a quiet Sunday"),
                    target = QuickTarget.NewChat,
                    onTargetChange = {},
                    onSend = { _, _ -> },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    @Test
    fun theQuickEntryEmpty() = modes.forEach { (mode, scheme) ->
        snapshot(
            "luna-desktop-quick-entry-empty-$mode",
            scheme,
            QUICK_ENTRY_WIDTH.value.toInt(),
            QUICK_ENTRY_MIN_HEIGHT.value.toInt(),
        ) {
            QuickEntryContent(text = TextFieldState(), target = QuickTarget.NewChat, onTargetChange = {}, onSend = { _, _ -> })
        }
    }

    @Test
    fun about() = modes.forEach { (mode, scheme) ->
        snapshot("luna-desktop-about-$mode", scheme, LUNA_ABOUT_SIZE.width.value.toInt(), LUNA_ABOUT_SIZE.height.value.toInt()) {
            LunaAboutContent(version = "1.4.0", onClose = {})
        }
    }

    @Test
    fun theTrayPictureSuitsEachSystem() {
        assertTrue(lunaTrayResource("Mac OS X") == "luna-tray-mono.svg")
        assertTrue(lunaTrayResource("Linux") == "luna-tray.svg")
        assertTrue(lunaTrayResource("Windows 11") == "luna-tray.svg")
        for (name in listOf("luna-tray.svg", "luna-tray-mono.svg")) {
            assertTrue(javaClass.classLoader.getResource(name) != null, "$name is missing from the resources")
        }
    }
}
