package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.shell.LunaShellTestTheme
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.assertTrue

/** Night and Dawn, by the name the PNGs carry. */
internal val chatNav4Modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)

/** The Flip's cover screen, in dp. */
internal const val COVER_W = 340
internal const val COVER_H = 350

/**
 * Draws [content] on Luna's sky to `shared/ui/build/magpie-snapshots/<name>.png` at 2x, as the other ports' snapshot
 * tests do, after letting its effects and animations settle.
 */
internal fun chatNav4Snapshot(name: String, scheme: ColorScheme, widthDp: Int = 360, heightDp: Int = 780, content: @Composable () -> Unit): File {
    val scale = 2f
    val out = File("build/magpie-snapshots/$name.png").absoluteFile
    out.parentFile.mkdirs()
    val errors = mutableListOf<Throwable>()
    val handler = CoroutineExceptionHandler { _, e -> errors += e }
    val sceneThread = SceneThread()
    ImageComposeScene((widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale), coroutineContext = sceneThread + handler) {
        LunaShellTestTheme(scheme, null, "en", 1f) {
            SkyBackground(Modifier.fillMaxSize().background(Theme[colors][background]), stars = false) { content() }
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
