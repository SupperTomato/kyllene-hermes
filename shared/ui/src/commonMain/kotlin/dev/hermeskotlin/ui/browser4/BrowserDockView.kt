package dev.hermeskotlin.ui.browser4

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Hand
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.MonitorOff
import com.composables.icons.lucide.MonitorPlay
import com.composables.icons.lucide.MonitorX
import com.composables.icons.lucide.MousePointerClick
import com.composables.icons.lucide.PanelRight
import com.composables.icons.lucide.PictureInPicture2
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.botscreen.BOT_SCREEN_CTRL_ALT_DEL
import dev.hermeskotlin.core.botscreen.BotScreenKeyEvent
import dev.hermeskotlin.core.botscreen.BotScreenModifier
import dev.hermeskotlin.core.botscreen.botScreenChord
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.botscreen.BotScreenKeyBar
import dev.hermeskotlin.ui.botscreen.BotScreenPaneStage
import dev.hermeskotlin.ui.botscreen.BotScreenUiState
import dev.hermeskotlin.ui.botscreen.BotScreenViewer
import dev.hermeskotlin.ui.botscreen.BotScreenViewerEvent
import dev.hermeskotlin.ui.botscreen.BotScreenViewerHandle
import dev.hermeskotlin.ui.botscreen.botScreenAspect
import dev.hermeskotlin.ui.botscreen.botScreenPaneStage
import dev.hermeskotlin.ui.botscreen.botScreenProblemText
import dev.hermeskotlin.ui.clearOfWindowControls
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.ListSpinner
import org.jetbrains.compose.resources.stringResource

/** What the pane's buttons do; a null one isn't offered here. */
internal class Browser4Actions(
    val onClose: () -> Unit = {},
    /** The sheet's fold: the bar alone, or the picture too (a phone's sheet only). */
    val onToggleFold: (() -> Unit)? = null,
    /** Into its own window (a desktop only), or back beside the chat. */
    val onPopOut: (() -> Unit)? = null,
    val onDock: (() -> Unit)? = null,
    val onWatch: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onTakeOver: () -> Unit = {},
    val onHandBack: () -> Unit = {},
    /** The cover screen's bar: the bot's screen over the app, where there's room for it. */
    val onOpenFull: (() -> Unit)? = null,
    val onViewerEvent: (BotScreenViewerEvent) -> Unit = {},
)

/**
 * The agent's browser in a pane: a bar with whose browser it is and what it's doing, the live picture of the bot's
 * screen where the browser runs (screen4's viewer), and who's in control with Take over or Hand back. [expanded] false
 * draws the bar alone (a phone's folded sheet, the cover screen). [screen] draws the picture: the app's viewer, or a
 * made-up page in the snapshots.
 */
@Composable
internal fun Browser4PaneView(
    state: BotScreenUiState,
    botName: String,
    browsing: Boolean,
    expanded: Boolean,
    actions: Browser4Actions,
    modifier: Modifier = Modifier,
    screen: @Composable (onHandle: (BotScreenViewerHandle) -> Unit, area: Modifier) -> Unit = { onHandle, area ->
        BotScreenViewer(state.streamUrl.orEmpty(), viewOnly = !state.holding, onHandle = onHandle, onEvent = actions.onViewerEvent, modifier = area)
    },
) {
    val stage = botScreenPaneStage(state)
    var handle by remember { mutableStateOf<BotScreenViewerHandle?>(null) }
    LaunchedEffect(handle, state.holding, state.stage) { handle?.viewOnly(!state.holding) }
    LaunchedEffect(handle, state.zoom) { handle?.setZoom(state.zoom) }
    val held = remember { mutableStateListOf<BotScreenModifier>() }
    LaunchedEffect(state.holding) { if (!state.holding) held.clear() }
    fun send(events: List<BotScreenKeyEvent>) {
        val h = handle ?: return
        if (!state.holding) return
        events.forEach { h.key(it.keysym, it.down) }
    }
    val aspect = state.status?.geometry?.let(::botScreenAspect)?.takeIf { state.streamUrl != null }
    val pictured = state.streamUrl != null
    val card = browser4Shape()
    Column(modifier.fillMaxSize()) {
        // One card, as a small browser window: the header, then (opened up) the picture's strip and the page, which
        // keeps its own shape. With a page it hugs it and sits centred in the pane, so no empty band hangs under it;
        // without one (stopped, failed, opening) it fills the pane around the note. Folded, the header alone.
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(start = Browser4Gutter, end = Browser4Gutter, top = if (expanded) 10.dp else 4.dp, bottom = if (expanded) 6.dp else 4.dp),
            contentAlignment = if (expanded && aspect != null) Alignment.Center else Alignment.TopCenter,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .then(if (expanded && aspect == null) Modifier.fillMaxHeight() else Modifier)
                    .glass(card),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Browser4Bar(state, stage, botName, browsing, expanded, actions)
                if (expanded && pictured) {
                    // The page in a darker bezel, so a bright page doesn't glare against the pane. The bezel's strip
                    // says whether the page is view only (or in your hands, with the accent around the page) and holds
                    // Take over or Hand back. Said on the frame, not over the page: on a desktop nothing draws over the
                    // browser that shows it. Corners step in concentrically from the card's.
                    val bezel = RoundedCornerShape(Theme[radii][radiusLarge] - 8.dp)
                    val pageShape = RoundedCornerShape(Theme[radii][radiusLarge] - 14.dp)
                    Column(
                        Modifier.fillMaxWidth()
                            .then(if (aspect == null) Modifier.weight(1f) else Modifier)
                            .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                            .clip(bezel)
                            .background(Theme[colors][well])
                            .border(1.dp, Theme[colors][stroke], bezel)
                            .padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (stage == BotScreenPaneStage.Watching) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 8.dp, top = 2.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Browser4ModeLabel(
                                    if (state.holding) stringResource(Res.string.browser4_you_in_control) else stringResource(Res.string.browser4_view_only),
                                    icon = if (state.holding) Lucide.Hand else Lucide.Eye,
                                    inControl = state.holding,
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.holding) {
                                    Browser4ActionButton(stringResource(Res.string.browser4_hand_back), onClick = actions.onHandBack, icon = Lucide.Hand, loading = state.busy)
                                } else {
                                    Browser4ActionButton(
                                        stringResource(Res.string.browser4_take_over),
                                        onClick = actions.onTakeOver,
                                        icon = Lucide.MousePointerClick,
                                        enabled = !state.busy,
                                        loading = state.busy,
                                    )
                                }
                            }
                        }
                        Box(
                            (if (aspect != null) Modifier.fillMaxWidth().aspectRatio(aspect, matchHeightConstraintsFirst = false) else Modifier.fillMaxSize())
                                .clip(pageShape)
                                .background(Theme[colors][surface], pageShape)
                                .border(if (state.holding) BorderStroke(2.dp, Theme[colors][accent]) else BorderStroke(1.dp, Theme[colors][stroke]), pageShape),
                        ) {
                            state.streamUrl?.let { screen({ handle = it }, Modifier.fillMaxSize()) }
                            Browser4StageContent(stage, state, botName, actions)
                        }
                    }
                } else if (expanded) {
                    // No page (stopped, failed, opening): the note in its place, on the card itself.
                    Box(Modifier.fillMaxWidth().weight(1f)) { Browser4StageContent(stage, state, botName, actions) }
                }
            }
        }
        // A phone has no keys for Esc, Tab or the arrows; a desktop's keyboard reaches the picture itself.
        if (stage == BotScreenPaneStage.Watching && state.holding && !isDesktop) {
            BotScreenKeyBar(
                held = held,
                compact = true,
                onKey = { keysym -> send(botScreenChord(keysym, held.toList())); held.clear() },
                onToggle = { mod -> if (mod in held) held.remove(mod) else held.add(mod) },
                onCtrlAltDel = { send(BOT_SCREEN_CTRL_ALT_DEL); held.clear() },
            )
        }
    }
}


/**
 * The pane's header, one card: the globe, whose browser it is over one status line, and the pane's own buttons. Folded
 * to a bar, Watch is its action and a live dot marks the status line; opened up, the picture's own strip says it's
 * live and holds Take over.
 */
@Composable
private fun Browser4Bar(state: BotScreenUiState, stage: BotScreenPaneStage, botName: String, browsing: Boolean, expanded: Boolean, actions: Browser4Actions) {
    val live = browsing && !state.holding && stage != BotScreenPaneStage.Failed && stage !in Browser4Unavailable && stage != BotScreenPaneStage.Stopped
    // Opened up while you hold it, the line says what that means; the frame says who holds it.
    val status = if (expanded && state.holding) stringResource(Res.string.browser4_in_control_detail) else browser4BarStatus(state, stage, botName, browsing)
    val statusColor = Theme[colors][if (state.holding) accentText else textSecondary]
    // On a finger's bar beside Watch, ✕ is a round button of its own on a quiet fill; opened up, or under a mouse
    // (named on hover), a plain toolbar button as its neighbours.
    val desktop = LocalDesktopLayout.current
    Row(
        Modifier
            .fillMaxWidth()
            // Clear of a desktop window's own buttons, which sit over its top right corner.
            .clearOfWindowControls()
            .padding(start = 14.dp, end = 8.dp, top = if (expanded) 6.dp else 4.dp, bottom = if (expanded) 6.dp else 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(Lucide.Globe, contentDescription = null, tint = Theme[colors][if (browsing) accentText else textSecondary], modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(
                stringResource(Res.string.browser4_title, botName),
                style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Opened up on a stopped, failed or missing browser, the note in the picture's place says it once.
            if (!expanded || (stage != BotScreenPaneStage.Stopped && stage != BotScreenPaneStage.Failed && stage !in Browser4Unavailable)) {
                Browser4StatusLine(status, live, statusColor, maxLines = if (expanded) 2 else 1)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (expanded) 2.dp else 8.dp)) {
            // The cover screen: an icon, so the line about what Hermes does keeps its room.
            actions.onOpenFull?.let { open ->
                IconButton(Lucide.Maximize2, stringResource(Res.string.browser4_watch), onClick = open, tint = Theme[colors][accentText], containerColor = Theme[colors][accent].fade(0.2f))
            }
            actions.onToggleFold?.let { toggle ->
                if (expanded) IconButton(Lucide.ChevronUp, stringResource(Res.string.browser4_fold), onClick = toggle)
                // Folded to its bar, Watch is the bar's one action: primary, a full touch target.
                else Button(
                    stringResource(Res.string.browser4_watch),
                    onClick = toggle,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Eye,
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                )
            }
            actions.onPopOut?.let { IconButton(Lucide.PictureInPicture2, stringResource(Res.string.browser4_pop_out), onClick = it) }
            actions.onDock?.let { IconButton(Lucide.PanelRight, stringResource(Res.string.browser4_dock), onClick = it) }
            if (actions.onPopOut != null || actions.onDock != null) Browser4ButtonRule()
            // ✕ hides the pane (or the bar) for this turn; Hermes goes on browsing.
            IconButton(
                Lucide.X,
                stringResource(Res.string.browser4_hide, botName),
                onClick = actions.onClose,
                tint = Theme[colors][if (desktop || expanded) textSecondary else text],
                containerColor = if (desktop || expanded) Color.Transparent else Theme[colors][well],
            )
        }
    }
}

/** The header's one status line; [live] puts the green live dot before it. */
@Composable
private fun Browser4StatusLine(words: String, live: Boolean, color: Color, maxLines: Int = 1) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (live) Browser4LiveDot(Modifier.size(7.dp))
        Text(words, style = Theme[typography][caption], color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** The bar's status: who holds the browser, or why there's no picture. */
@Composable
private fun browser4BarStatus(state: BotScreenUiState, stage: BotScreenPaneStage, botName: String, browsing: Boolean): String = when {
    state.holding -> stringResource(Res.string.browser4_you_in_control)
    state.lease?.heldByHuman == true -> stringResource(Res.string.browser4_someone_in_control)
    stage == BotScreenPaneStage.Watching -> stringResource(if (browsing) Res.string.browser4_status_browsing else Res.string.browser4_status_watching, botName)
    stage == BotScreenPaneStage.Opening || stage == BotScreenPaneStage.Looking -> stringResource(Res.string.browser4_status_opening)
    stage == BotScreenPaneStage.Stopped -> stringResource(Res.string.browser4_status_stopped)
    stage == BotScreenPaneStage.Failed -> stringResource(Res.string.browser4_failed_title)
    stage in Browser4Unavailable -> stringResource(Res.string.browser4_unavailable_title)
    browsing -> stringResource(Res.string.browser4_status_browsing, botName)
    else -> stringResource(Res.string.browser4_status_ready)
}

private val Browser4Unavailable = setOf(BotScreenPaneStage.Unsupported, BotScreenPaneStage.HostUnsupported, BotScreenPaneStage.NotInstalled, BotScreenPaneStage.Blocked)

/** The picture's place when there's no picture: a spinner, or why not and the one thing to do. */
@Composable
private fun Browser4StageContent(stage: BotScreenPaneStage, state: BotScreenUiState, botName: String, actions: Browser4Actions) {
    when (stage) {
        BotScreenPaneStage.Watching -> Unit
        BotScreenPaneStage.Looking, BotScreenPaneStage.Opening -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ListSpinner() }
        BotScreenPaneStage.Unsupported, BotScreenPaneStage.HostUnsupported, BotScreenPaneStage.NotInstalled, BotScreenPaneStage.Blocked ->
            Browser4Empty(Lucide.MonitorX, stringResource(Res.string.browser4_unavailable_title), stringResource(Res.string.browser4_unavailable_body))
        BotScreenPaneStage.Stopped -> Browser4Empty(
            Lucide.MonitorOff,
            stringResource(Res.string.browser4_status_stopped),
            stringResource(Res.string.browser4_stopped_body, botName),
        ) { Button(stringResource(Res.string.browser4_start), onClick = actions.onStart, leadingIcon = Lucide.MonitorPlay, size = ButtonSize.Small) }
        BotScreenPaneStage.Ready -> Browser4Empty(
            Lucide.Globe,
            stringResource(Res.string.browser4_status_ready),
            stringResource(Res.string.browser4_ready_body),
        ) { Button(stringResource(Res.string.browser4_watch), onClick = actions.onWatch, leadingIcon = Lucide.Eye, size = ButtonSize.Small) }
        BotScreenPaneStage.Failed -> Browser4Empty(
            Lucide.MonitorOff,
            stringResource(Res.string.browser4_failed_title),
            state.problem?.let { botScreenProblemText(it) } ?: stringResource(Res.string.browser4_failed_title),
            error = true,
        ) { Button(stringResource(Res.string.browser4_open_again), onClick = actions.onWatch, leadingIcon = Lucide.MonitorPlay, size = ButtonSize.Small) }
    }
}

/** A quiet note in the picture's place: an icon, a line, a reason, and a button. Small, as the pane may be. */
@Composable
private fun Browser4Empty(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    error: Boolean = false,
    iconTint: Color? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = iconTint ?: Theme[colors][if (error) danger else textSecondary], modifier = Modifier.size(32.dp))
        Text(
            title,
            style = Theme[typography][heading],
            color = Theme[colors][text],
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp),
        )
        Text(
            body,
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).widthIn(max = 340.dp),
        )
        action?.let { Box(Modifier.padding(top = 18.dp)) { it() } }
    }
}

/** The pane's place when its browser is in a window of its own: say so, and Dock to bring it back. */
@Composable
internal fun Browser4PoppedOutNote(botName: String, onDock: () -> Unit, onClose: () -> Unit) {
    val frame = browser4Shape()
    // One card with even margins; ✕ in its corner, the note in its middle.
    Box(Modifier.fillMaxSize().padding(Browser4Gutter).glass(frame)) {
        Browser4Empty(
            Lucide.PictureInPicture2,
            stringResource(Res.string.browser4_popped_out, botName),
            stringResource(Res.string.browser4_popped_out_body),
            iconTint = Theme[colors][accentText],
        ) {
            Browser4ActionButton(stringResource(Res.string.browser4_dock), onClick = onDock, icon = Lucide.PanelRight)
        }
        IconButton(Lucide.X, stringResource(Res.string.browser4_hide, botName), onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
}

/** The sheet's handle: a short bar to tap, under the sheet, that folds or unfolds it. */
@Composable
internal fun Browser4SheetHandle(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(40.dp).height(5.dp).clip(CircleShape).background(Theme[colors][textTertiary].fade(0.6f)))
    }
}
