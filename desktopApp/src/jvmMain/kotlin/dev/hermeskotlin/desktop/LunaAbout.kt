package dev.hermeskotlin.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.MoonOrb
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.designsystem.components.skyBackground
import dev.hermeskotlin.designsystem.lunaCrescent
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.HeraldMark
import dev.hermeskotlin.designsystem.wordmark
import dev.hermeskotlin.desktop.resources.*
import dev.hermeskotlin.ui.HeraldTheme
import org.jetbrains.compose.resources.stringResource

internal val LUNA_ABOUT_SIZE = DpSize(380.dp, 420.dp)

/** Luna's About window, from the tray or macOS's app menu: small, centred, closed with Esc or Close. */
@Composable
fun LunaAboutWindow(visible: Boolean, version: String?, onClose: () -> Unit) {
    if (!visible) return
    val state = rememberWindowState(size = LUNA_ABOUT_SIZE, position = WindowPosition(Alignment.Center))
    Window(
        onCloseRequest = onClose,
        state = state,
        title = stringResource(Res.string.tray_about),
        resizable = false,
        icon = rememberVectorPainter(HeraldMark),
        onKeyEvent = { event -> (event.type == KeyEventType.KeyDown && event.key == Key.Escape).also { if (it) onClose() } },
    ) {
        HeraldTheme {
            val ground = Theme[colors][background]
            LaunchedEffect(ground) { paintWindowBackground(window, ground) }
            LunaAboutContent(version, onClose)
        }
    }
}

/**
 * What the About window shows, on Luna's sky: the moon, the wordmark, the version, one line on what Luna is, and
 * Close. The moon is Hermes's, tonight's phase.
 */
@Composable
internal fun LunaAboutContent(version: String?, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().skyBackground(stars = true), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .padding(20.dp)
                .fillMaxWidth()
                .glass(RoundedCornerShape(Theme[radii][radiusLarge]))
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(100.dp), contentAlignment = Alignment.Center) { MoonOrb(68.dp) }
            Spacer(Modifier.height(8.dp))
            Text("Luna", style = Theme[typography][wordmark])
            Text(
                version?.let { stringResource(Res.string.luna_about_version, it) } ?: stringResource(Res.string.luna_about_dev_build),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(Res.string.luna_about_line),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            Button(stringResource(Res.string.luna_about_close), onClick = onClose, variant = ButtonVariant.Secondary)
        }
    }
}
