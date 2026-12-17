package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Atom
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.ReactComponents
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.ReplyFence
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.ui.chat.WidgetWebView
import dev.hermeskotlin.ui.chat.rememberWidgetTheme
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A React component from a reply as a card: its name as the title, and Run, which (only then) loads the bundled React
 * and Sucrase, transpiles the component on the device and runs it in the sandboxed widget viewer: no network, files,
 * storage or gateway session. A component that fails shows its error there, with Retry. The code is in the card.
 */
@Composable
internal fun ReactCard(component: ReactComponents.Component, fence: ReplyFence) {
    var running by remember { mutableStateOf(false) }
    FenceCardFrame(component.title, Lucide.Atom, fence.code, fence.language, fence.style) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(Res.string.rcards_react), style = Theme[typography][bodySmall], color = Theme[colors][text])
                Text(pluralStringResource(Res.plurals.rcards_artifact_lines, component.lines, component.lines), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                Text(stringResource(Res.string.rcards_artifact_sandbox), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            Button(stringResource(Res.string.rcards_react_run), onClick = { running = true }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Play)
        }
    }
    if (running) ReactViewer(component, onClose = { running = false })
}

@Composable
private fun ReactViewer(component: ReactComponents.Component, onClose: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var problem by remember(attempt) { mutableStateOf<String?>(null) }
    // Read from the app's own resources on the tap, never before.
    val runtime by produceState<String?>(null) {
        value = runCatching { Res.readBytes("files/replycards/react-runtime.js").decodeToString() }.getOrNull() ?: ""
    }
    Dialog(
        visible = true,
        onDismissRequest = onClose,
        title = component.title,
        actions = {
            Button(stringResource(Res.string.rcards_react_retry), onClick = { attempt++ }, variant = ButtonVariant.Ghost, leadingIcon = Lucide.RefreshCw)
            Button(stringResource(Res.string.rcards_close), onClick = onClose, variant = ButtonVariant.Ghost)
        },
    ) {
        val theme = rememberWidgetTheme()
        val box = Modifier.fillMaxWidth().height(460.dp)
        when (val js = runtime) {
            null -> Box(box, contentAlignment = Alignment.Center) { Spinner() }
            "" -> Text(stringResource(Res.string.rcards_viewer_unavailable), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            else -> {
                val page = remember(component, js) { ReactComponents.page(component, js) }
                key(attempt) {
                    if (problem == null) WidgetWebView(page, theme, component.title, box, onReport = {}, onFailure = { problem = it })
                }
            }
        }
        problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary]) }
    }
}
