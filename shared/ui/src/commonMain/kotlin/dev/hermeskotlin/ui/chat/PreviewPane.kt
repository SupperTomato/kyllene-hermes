package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.PageSnapshot
import dev.hermeskotlin.core.chat.PreviewDestination
import dev.hermeskotlin.core.chat.PreviewHost
import dev.hermeskotlin.core.chat.PreviewRefusal
import dev.hermeskotlin.core.chat.PreviewTarget
import dev.hermeskotlin.core.chat.resolvePreviewTarget
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.resources.*
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin

/**
 * What the page view shows and can do, shared between the platform view that owns the page and the pane around
 * it. Also the [PreviewHost] the agent's `preview.read` and `preview.act` are answered from.
 */
class PreviewController : PreviewHost {
    var title by mutableStateOf("")
    var address by mutableStateOf("")
    var loading by mutableStateOf(true)
    var failed by mutableStateOf(false)

    /** Set by the platform view while it is alive. */
    var read: (suspend () -> PageSnapshot?)? = null
    var drive: (suspend (JsonObject) -> String?)? = null
    var reload: (() -> Unit)? = null

    override suspend fun snapshot(): PageSnapshot? = read?.invoke()

    override suspend fun act(params: JsonObject): String? = drive?.invoke(params)
}

/**
 * The page at [url] in a view with no gateway sign-in and no bridge to the app. It reloads when [version] moves, and
 * keeps [controller] up to date. [host] is the gateway's, for what a link in the page points at.
 */
@Composable
internal expect fun PreviewWebView(url: String, version: Int, controller: PreviewController, host: String, modifier: Modifier)

/**
 * Whether this platform draws pages in the pane. Without it the pane is its title bar with Open in the browser,
 * and the agent's questions about the page are declined, left to a Desktop window that shows it.
 */
internal expect val previewPageViewAvailable: Boolean

/**
 * The page or file the agent opened with `preview.open`, in the chat's own column above the conversation, so the
 * chat stays usable beside it. A web address (the gateway's own `localhost` read as the gateway) opens in the page
 * view; a file on the gateway goes to the file viewer; anything else says why it won't open. [minimised] folds it
 * to its title bar, with the page still loaded and still readable by the agent. The handle under it drags the
 * split between the page and the chat.
 */
@Composable
internal fun ColumnScope.PreviewPane(
    target: PreviewTarget,
    host: String,
    minimised: Boolean,
    onToggle: () -> Unit,
    /** The share of the chat's height the open pane takes, and the drag that changes it. */
    fraction: Float,
    onFraction: (Float) -> Unit,
    attach: (PreviewHost?) -> Unit,
    onOpenFile: (GatewayFile) -> Unit,
    onClose: () -> Unit,
) {
    val destination = remember(target.target, host) { resolvePreviewTarget(target.target, host) }
    val close by rememberUpdatedState(onClose)
    val openFile by rememberUpdatedState(onOpenFile)
    when (destination) {
        is PreviewDestination.File -> LaunchedEffect(destination, target.version) {
            openFile(GatewayFile(destination.path))
            close()
        }
        is PreviewDestination.Refused -> PreviewRefusalCard(target.target, destination, onClose)
        is PreviewDestination.Web -> {
            val controller = remember(destination.url) { PreviewController() }
            val drawn = previewPageViewAvailable
            DisposableEffect(controller, drawn) {
                if (drawn) attach(controller)
                onDispose { attach(null) }
            }
            val uriHandler = LocalUriHandler.current
            var paneHeight by remember { mutableIntStateOf(0) }
            val share by rememberUpdatedState(fraction)
            // Weighted against the chat's own weight of 1, so the pane takes [fraction] of the two together.
            val weight = (fraction / (1f - fraction)).coerceIn(0.05f, 20f)
            Column(
                (if (minimised || !drawn) Modifier else Modifier.weight(weight)).fillMaxWidth()
                    .onSizeChanged { paneHeight = it.height }
                    .background(Theme[colors][background]),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(Lucide.X, contentDescription = stringResource(Res.string.portmedia_preview_close), onClick = onClose)
                    Column(Modifier.weight(1f)) {
                        Text(
                            controller.title.ifBlank { target.label.ifBlank { stringResource(Res.string.portmedia_preview_title) } },
                            style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                            color = Theme[colors][textColor],
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            controller.address.ifBlank { destination.url },
                            style = Theme[typography][caption],
                            color = Theme[colors][textTertiary],
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                    }
                    if (drawn && controller.loading) Spinner(Modifier.size(16.dp))
                    if (drawn) {
                        IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.portmedia_preview_reload), onClick = { controller.reload?.invoke() })
                    }
                    IconButton(Lucide.ExternalLink, contentDescription = stringResource(Res.string.portmedia_preview_open_browser), onClick = {
                        runCatching { uriHandler.openUri(controller.address.ifBlank { destination.url }) }
                    })
                    if (drawn) {
                        IconButton(
                            if (minimised) Lucide.ChevronDown else Lucide.ChevronUp,
                            contentDescription = stringResource(if (minimised) Res.string.portmedia_preview_show else Res.string.portmedia_preview_minimise),
                            onClick = onToggle,
                        )
                    }
                }
                // Folded, the page stays in the layout one dp high: still loaded, still readable.
                if (drawn) Box((if (minimised) Modifier.height(1.dp) else Modifier.weight(1f)).fillMaxWidth()) {
                    PreviewWebView(destination.url, target.version, controller, host, Modifier.fillMaxSize())
                    if (controller.failed && !minimised) {
                        Column(
                            Modifier.fillMaxSize().background(Theme[colors][background]).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        ) {
                            Text(stringResource(Res.string.portmedia_preview_failed), style = Theme[typography][body], color = Theme[colors][textColor])
                            Text(
                                stringResource(Res.string.portmedia_preview_failed_hint),
                                style = Theme[typography][bodySmall],
                                color = Theme[colors][textTertiary],
                                textAlign = TextAlign.Center,
                            )
                            Button(stringResource(Res.string.chat_retry), onClick = {
                                controller.failed = false
                                controller.reload?.invoke()
                            }, size = ButtonSize.Small)
                        }
                    }
                }
                if (!minimised && drawn) {
                    // The handle between the page and the chat: drag to give either more room.
                    Box(
                        Modifier.fillMaxWidth().height(18.dp).pointerInput(Unit) {
                            detectVerticalDragGestures { change, dy ->
                                change.consume()
                                if (paneHeight > 0) onFraction((share + dy * share / paneHeight).coerceIn(PREVIEW_MIN_SHARE, PREVIEW_MAX_SHARE))
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.width(40.dp).height(4.dp).background(Theme[colors][textTertiary], RoundedCornerShape(2.dp)))
                    }
                }
            }
        }
    }
}

internal const val PREVIEW_MIN_SHARE = 0.2f
internal const val PREVIEW_MAX_SHARE = 0.8f

@Composable
private fun PreviewRefusalCard(target: String, refused: PreviewDestination.Refused, onClose: () -> Unit) {
    val reason = when (refused.reason) {
        PreviewRefusal.Empty -> stringResource(Res.string.portmedia_preview_refused_empty)
        PreviewRefusal.Scheme -> stringResource(Res.string.portmedia_preview_refused_scheme, refused.detail)
        PreviewRefusal.SignIn -> stringResource(Res.string.portmedia_preview_refused_sign_in)
        PreviewRefusal.NoHost -> stringResource(Res.string.portmedia_preview_refused_no_host)
        PreviewRefusal.Cleartext -> stringResource(Res.string.portmedia_preview_refused_cleartext, refused.detail)
    }
    Column(
        Modifier.fillMaxWidth().background(Theme[colors][background]).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(Res.string.portmedia_preview_refused_title),
            style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
            color = Theme[colors][textColor],
        )
        Text(reason, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], textAlign = TextAlign.Center)
        Text(target, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
        Button(stringResource(Res.string.portmedia_preview_close), onClick = onClose, size = ButtonSize.Small)
    }
}

/**
 * The pane for the chat's [preview] (null when the agent has none open), for the chat's column: folded state and
 * the split kept across recompositions, the page attached to the open chat so the agent can read and drive it, and
 * a file target handed to [onOpenFile]. [gatewayHost] is what `localhost` in the agent's address means.
 */
@Composable
internal fun rememberAgentPreviewPane(
    preview: PreviewTarget?,
    gatewayHost: String,
    onOpenFile: (GatewayFile) -> Unit,
): (@Composable ColumnScope.() -> Unit)? {
    // Looked up, not injected: a screen without the chat host (a preview, a test) just has no pane to attach.
    val koin = getKoin()
    val host = remember(koin) { koin.getOrNull<ChatHost>() }
    var folded by rememberSaveable { mutableStateOf(false) }
    var share by rememberSaveable { mutableStateOf(0.5f) }
    LaunchedEffect(preview?.version) { folded = false }
    val openFile by rememberUpdatedState(onOpenFile)
    if (preview == null) return null
    return {
        PreviewPane(
            target = preview,
            host = gatewayHost,
            minimised = folded,
            onToggle = { folded = !folded },
            fraction = share,
            onFraction = { share = it },
            attach = { page -> host?.session?.value?.attachPreview(page) },
            onOpenFile = { openFile(it) },
            onClose = { host?.session?.value?.closePreview() },
        )
    }
}
