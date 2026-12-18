package dev.hermeskotlin.ui.browser4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.botscreen.BotScreenStage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.LocalFoldHinge
import dev.hermeskotlin.ui.LocalWindowFit
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.botscreen.BotScreenOpener
import dev.hermeskotlin.ui.botscreen.BotScreenPaneStage
import dev.hermeskotlin.ui.botscreen.BotScreenTarget
import dev.hermeskotlin.ui.botscreen.BotScreenUiState
import dev.hermeskotlin.ui.botscreen.BotScreenViewModel
import dev.hermeskotlin.ui.botscreen.BotScreenViewer
import dev.hermeskotlin.ui.botscreen.botScreenEventAbout
import dev.hermeskotlin.ui.botscreen.botScreenPaneStage
import dev.hermeskotlin.ui.botscreen.rememberBotScreenOffered
import dev.hermeskotlin.ui.chat.ChatTarget
import dev.hermeskotlin.ui.chat.ChatViewModel
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.mp.KoinPlatform
import kotlin.math.roundToInt

/** The chat's way to the pane: whether it's open, and the globe's tap. Null where the gateway has no bot's screen. */
class Browser4DockHandle(val open: Boolean, val toggle: () -> Unit)

/** Provided by [BrowserDock] to the chat it wraps, for the composer's globe; null elsewhere and in tests. */
val LocalBrowserDock = compositionLocalOf<Browser4DockHandle?> { null }

/**
 * The chat with Hermes's browser beside it (round 4, browser4). The browser is Hermes's own, where its browser tools
 * run: the bot's screen on the gateway (Bot Desktop), drawn by screen4's viewer. Docked on the right on a desktop and
 * on an unfolded foldable or tablet, on the upright half of a Flip in table-top, and as a sheet over the top of the
 * chat on a phone; the chat keeps working beside it. It opens from the composer's globe, or by itself while Hermes
 * uses its browser in this chat (Settings › Chats, on by default; on a phone folded to its bar). Watching only: the
 * user's taps reach the browser after Take over, as on the bot's screen. The chat is drawn at the same place whatever
 * the pane does, so it keeps its scroll and its draft.
 *
 * After two forks' prototypes (MIT; the commits' Source lines name them): a docked shared browser beside the desktop
 * composer, and a foldable browser workspace.
 */
@Composable
fun BrowserDock(target: ChatTarget, chat: ChatViewModel, content: @Composable () -> Unit) {
    BrowserDockFor(target, chat.state, content)
}

@Composable
private fun BrowserDockFor(target: ChatTarget, chatState: StateFlow<ChatState>, content: @Composable () -> Unit) {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val offered = rememberBotScreenOffered()
    // Asked for only where the gateway has a bot's screen, so the bot's-screen modules are known to be there (a
    // partial Koin graph in a test has neither).
    val viewModel: BotScreenViewModel? = if (koin != null && offered) koinViewModel(key = BROWSER4_VIEW_MODEL) else null
    val ui = viewModel?.state?.collectAsStateWithLifecycle()?.value ?: BotScreenUiState()
    val dock = LocalAppSettings.current.browserDock
    val chatNow by chatState.collectAsStateWithLifecycle()
    val activity = remember(chatNow.messages, chatNow.running) { runCatching { browser4Activity(chatNow) }.getOrDefault(Browser4Activity(null, false, false)) }
    val place = target.gateway.gatewayUrl to target.profile
    var open by remember(place) { mutableStateOf(Browser4Open()) }
    LaunchedEffect(activity, dock.autoOpen, offered) { if (offered) open = open.after(activity, dock.autoOpen) }
    val label = target.bot?.label ?: target.profile ?: "Hermes"
    val bot = remember(place, label) { BotScreenTarget(target.profile, label) }
    // The view model follows the pane: bound while it's open (a status read, nothing opened), let go when it closes,
    // which hands the browser back if the user held it.
    val wanted = offered && open.open && viewModel != null
    LaunchedEffect(wanted, bot) { if (wanted) viewModel?.bind(bot) else viewModel?.leave() }
    DisposableEffect(viewModel) { onDispose { viewModel?.leave() } }
    // Opened by Hermes's browsing, it shows once the gateway says the screen runs, so a browser elsewhere (a cloud
    // one) opens no pane that only says it's stopped.
    val shown = wanted && (open.byUser || ui.status?.running == true || ui.stage != BotScreenStage.Idle)
    var expanded by remember(place) { mutableStateOf(false) }
    var popped by remember(place) { mutableStateOf(false) }
    LaunchedEffect(open.open, open.byUser) {
        if (!open.open) popped = false
        expanded = open.open && open.byUser
    }
    val handle = if (offered) Browser4DockHandle(open.open) {
        open = if (open.open) open.closed(activity) else open.openedByUser()
        if (open.open) expanded = true
    } else null
    val hinge = LocalFoldHinge.current
    val fit = LocalWindowFit.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = browser4Layout(maxWidth, fit, hinge, isDesktop)
        val inWindow = shown && !(popped && browser4PopOutSupported)
        val savedWidth = dock.paneWidthDp?.dp
        var dragged by remember { mutableStateOf<Dp?>(null) }
        val hingeRight = hinge?.takeIf { it.book }?.let { with(density) { it.right.toDp() } }
        val sideWidth = if (shown && layout == Browser4Layout.Side) dragged ?: browser4SideWidth(maxWidth, savedWidth, hingeRight) else 0.dp
        val hingeBottom = hinge?.takeIf { it.tableTop }?.let { with(density) { it.bottom.toDp() } }
        // The status bar's room comes on top of the sheet's own, so the bar is never squeezed under it.
        val topInset = with(density) { WindowInsets.safeDrawing.getTop(density).toDp() }
        val topHeight = when {
            !inWindow -> 0.dp
            layout == Browser4Layout.TableTop -> hingeBottom ?: (topInset + browser4SheetHeight(maxHeight))
            layout == Browser4Layout.Sheet -> topInset + if (expanded) browser4SheetHeight(maxHeight) else BROWSER4_BAR_HEIGHT
            layout == Browser4Layout.Bar -> topInset + BROWSER4_BAR_HEIGHT
            else -> 0.dp
        }
        val sideShown = inWindow && layout == Browser4Layout.Side
        val endPad = if (sideShown) sideWidth else 0.dp
        // The chat: always this slot, only its room changes.
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = topHeight, end = endPad)
                .consumeWindowInsets(PaddingValues(top = topHeight, end = endPad)),
        ) {
            CompositionLocalProvider(
                LocalBrowserDock provides handle,
                // In table-top the chat has the flat half to itself: its composer isn't lifted to the hinge again.
                LocalFoldHinge provides if (inWindow && layout == Browser4Layout.TableTop) null else hinge,
                content = content,
            )
        }
        if (!shown || viewModel == null) return@BoxWithConstraints
        val stage = botScreenPaneStage(ui)
        val pictured = popped && browser4PopOutSupported || when (layout) {
            Browser4Layout.Side, Browser4Layout.TableTop -> true
            Browser4Layout.Sheet -> expanded
            Browser4Layout.Bar -> false
        }
        // The tap that opened it, or the pane opening for Hermes's browsing where there's room, is the tap to watch.
        var watched by remember(bot, open.open) { mutableStateOf(false) }
        LaunchedEffect(stage, pictured, watched) {
            if (pictured && stage == BotScreenPaneStage.Ready && !watched) {
                watched = true
                viewModel.watch()
            }
        }
        // Moved to another place (folded, popped out, docked back), the picture is a new page; a ticket is good once.
        val placement = if (popped && browser4PopOutSupported) "window" else layout.name + pictured
        var lastPlacement by remember { mutableStateOf(placement) }
        LaunchedEffect(placement) {
            if (placement == lastPlacement) return@LaunchedEffect
            lastPlacement = placement
            if (!pictured) {
                // Folded: the stream closes and the browser goes back to Hermes; the bar still says how it is.
                viewModel.leave()
                viewModel.bind(bot)
                watched = false
            } else if (ui.stage == BotScreenStage.Connected || ui.stage == BotScreenStage.Opening) viewModel.watch()
        }
        val currentStream by rememberUpdatedState(ui.streamUrl)
        val close = { open = open.closed(activity) }
        val actions = Browser4Actions(
            onClose = close,
            onToggleFold = if (layout == Browser4Layout.Sheet && !popped) ({ expanded = !expanded }) else null,
            onPopOut = if (browser4PopOutSupported && layout == Browser4Layout.Side && !popped) ({ popped = true }) else null,
            onDock = if (popped) ({ popped = false }) else null,
            onWatch = viewModel::watch,
            onStart = viewModel::start,
            onTakeOver = viewModel::takeOver,
            onHandBack = viewModel::handBack,
            onOpenFull = if (layout == Browser4Layout.Bar) ({ BotScreenOpener.open(bot); close() }) else null,
        )
        val stream = ui.streamUrl
        val screen: @Composable (onHandle: (dev.hermeskotlin.ui.botscreen.BotScreenViewerHandle) -> Unit, area: Modifier) -> Unit = { onHandle, area ->
            // Each page speaks for the stream it was opened with: a page being replaced says nothing about the next.
            if (stream != null) androidx.compose.runtime.key(stream) {
                BotScreenViewer(stream, viewOnly = !ui.holding, onHandle = onHandle, onEvent = { event ->
                    botScreenEventAbout(stream, currentStream.orEmpty(), event)?.let(viewModel::viewerEvent)
                }, modifier = area)
            }
        }
        PlatformBackHandler(enabled = layout == Browser4Layout.Sheet && expanded && !popped) { expanded = false }
        val pane: @Composable (Modifier) -> Unit = { modifier ->
            Browser4PaneView(ui, label, activity.browsing, expanded = pictured, actions = actions, modifier = modifier, screen = screen)
        }
        if (popped && browser4PopOutSupported) {
            Browser4PopOutWindow(stringResource(Res.string.browser4_window_title, label), onClose = { popped = false }) {
                Box(Modifier.fillMaxSize().skyBackground()) { pane(Modifier) }
            }
            return@BoxWithConstraints
        }
        when (layout) {
            Browser4Layout.Side -> Browser4SideFrame(
                Modifier.align(Alignment.TopEnd).width(sideWidth).fillMaxHeight()
                    .background(Theme[colors][background])
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom)),
                // A book-style fold keeps the pane to the right page; elsewhere its edge drags, as the detail rail's does.
                resizable = hingeRight == null,
                edge = { area ->
                    if (hingeRight == null) {
                        dev.hermeskotlin.ui.chat.DetailRailDivider(
                            width = sideWidth,
                            limits = browser4SideLimits(this@BoxWithConstraints.maxWidth),
                            onDragWidth = { dragged = it },
                            onSaveWidth = { width -> browser4SaveWidth(width?.value?.roundToInt()) },
                            modifier = area,
                        )
                    }
                },
            ) { pane(Modifier) }
            Browser4Layout.TableTop -> Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(topHeight)) {
                // The chat's own ground mirrored up from its edge: the sky runs on across the join.
                Browser4SheetBackdrop(this@BoxWithConstraints.maxHeight - topHeight, Modifier.matchParentSize())
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) { pane(Modifier) }
            }
            Browser4Layout.Sheet, Browser4Layout.Bar -> Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(topHeight)) {
                Browser4SheetBackdrop(this@BoxWithConstraints.maxHeight - topHeight, Modifier.matchParentSize())
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    pane(Modifier.weight(1f))
                    if (layout == Browser4Layout.Sheet && expanded) {
                        Browser4SheetHandle(Modifier.clickable(onClickLabel = stringResource(Res.string.browser4_fold)) { expanded = false })
                    }
                }
            }
        }
    }
}

/** The composer's globe: opens Hermes's browser beside the chat, or closes it. Drawn only where [LocalBrowserDock] is. */
@Composable
internal fun Browser4Globe() {
    val dock = LocalBrowserDock.current ?: return
    IconButton(
        Lucide.Globe,
        contentDescription = stringResource(if (dock.open) Res.string.browser4_close else Res.string.browser4_open),
        onClick = dock.toggle,
        tint = Theme[colors][if (dock.open) accentText else textSecondary],
    )
}

/** Keeps the docked pane's width as dragged; null goes back to the default. */
private fun browser4SaveWidth(width: Int?) {
    val store = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<dev.hermeskotlin.core.settings.SettingsStore>() }.getOrNull() ?: return
    store.update { it.copy(browserDock = it.browserDock.copy(paneWidthDp = width)) }
}

/** The bar's height when the pane is folded to it. */
internal val BROWSER4_BAR_HEIGHT = 64.dp

/** The pane's own view model, apart from the one the bot's screen over the app uses. */
private const val BROWSER4_VIEW_MODEL = "browser4-dock"

/** Whether the pane can go into a window of its own here (a desktop). */
internal expect val browser4PopOutSupported: Boolean

/** The pane in a window of its own, [title]d; closing it docks the pane again. */
@Composable
internal expect fun Browser4PopOutWindow(title: String, onClose: () -> Unit, content: @Composable () -> Unit)
