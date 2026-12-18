package dev.hermeskotlin.ui.browser4

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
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
    Column(modifier.fillMaxSize()) {
        Browser4Bar(state, stage, botName, browsing, expanded, actions)
        if (!expanded) return@Column
        if (stage in Browser4ControlStages) Browser4Control(state, canTakeOver = stage == BotScreenPaneStage.Watching, actions)
        val shape = RoundedCornerShape(Theme[radii][radiusMedium])
        val aspect = state.status?.geometry?.let(::botScreenAspect)?.takeIf { state.streamUrl != null }
        // The page keeps its own shape, just under the bar, as a browser window's page starts under its toolbar.
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.TopCenter) {
            Box(
                (if (aspect != null) Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = false) else Modifier.fillMaxSize())
                    .clip(shape)
                    .background(Theme[colors][surface], shape)
                    .border(if (state.holding) BorderStroke(2.dp, Theme[colors][accent]) else BorderStroke(1.dp, Theme[colors][stroke]), shape),
            ) {
                state.streamUrl?.let { screen({ handle = it }, Modifier.fillMaxSize()) }
                Browser4StageContent(stage, state, botName, actions)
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

private val Browser4ControlStages = setOf(BotScreenPaneStage.Watching, BotScreenPaneStage.Opening, BotScreenPaneStage.Ready, BotScreenPaneStage.Failed)

/** The pane's bar: the globe, whose browser and what it does now, and the pane's own buttons. */
@Composable
private fun Browser4Bar(state: BotScreenUiState, stage: BotScreenPaneStage, botName: String, browsing: Boolean, expanded: Boolean, actions: Browser4Actions) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Row(
        Modifier
            .fillMaxWidth()
            // Clear of a desktop window's own buttons, which sit over its top right corner.
            .clearOfWindowControls()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .glass(shape)
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            UnstyledIcon(Lucide.Globe, contentDescription = null, tint = Theme[colors][if (browsing) accentText else textSecondary], modifier = Modifier.size(18.dp))
            // Hermes is browsing now: a small dot on the globe, as a live tab shows.
            if (browsing) Box(Modifier.offset(x = 2.dp, y = (-2).dp).size(7.dp).clip(CircleShape).background(Theme[colors][accent]))
        }
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                stringResource(Res.string.browser4_title, botName),
                style = Theme[typography][label],
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                browser4BarStatus(state, stage, botName, browsing),
                style = Theme[typography][caption],
                color = Theme[colors][if (state.holding) accentText else textSecondary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // The cover screen: an icon, so the line about what Hermes does keeps its room.
        actions.onOpenFull?.let { open -> IconButton(Lucide.Maximize2, stringResource(Res.string.browser4_watch), onClick = open, tint = Theme[colors][accentText]) }
        actions.onToggleFold?.let { toggle ->
            if (expanded) IconButton(Lucide.ChevronUp, stringResource(Res.string.browser4_fold), onClick = toggle)
            else Button(stringResource(Res.string.browser4_watch), onClick = toggle, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.ChevronDown)
        }
        actions.onPopOut?.let { IconButton(Lucide.PictureInPicture2, stringResource(Res.string.browser4_pop_out), onClick = it) }
        actions.onDock?.let { IconButton(Lucide.PanelRight, stringResource(Res.string.browser4_dock), onClick = it) }
        IconButton(Lucide.X, stringResource(Res.string.browser4_close), onClick = actions.onClose)
    }
}

/** The bar's second line: who holds the browser, or why there's no picture. */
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

/** Who holds the browser and the button that changes it: Take over (a second tap) or, in control, Hand back. */
@Composable
private fun Browser4Control(state: BotScreenUiState, canTakeOver: Boolean, actions: Browser4Actions) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val inControl = state.holding
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .then(
                if (inControl) Modifier.clip(shape).background(Theme[colors][accentSoft]).border(BorderStroke(1.dp, Theme[colors][accentStroke]), shape)
                else Modifier.glass(shape),
            )
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UnstyledIcon(
            if (inControl) Lucide.Hand else Lucide.Eye,
            contentDescription = null,
            tint = Theme[colors][if (inControl) accentText else textSecondary],
            modifier = Modifier.size(16.dp),
        )
        Text(
            stringResource(if (inControl) Res.string.browser4_in_control_detail else Res.string.browser4_watching_detail),
            style = Theme[typography][bodySmall],
            color = Theme[colors][if (inControl) accentText else textSecondary],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (inControl) {
            Button(stringResource(Res.string.browser4_hand_back), onClick = actions.onHandBack, size = ButtonSize.Small, loading = state.busy)
        } else {
            Button(
                stringResource(Res.string.browser4_take_over),
                onClick = actions.onTakeOver,
                size = ButtonSize.Small,
                leadingIcon = Lucide.MousePointerClick,
                enabled = canTakeOver && !state.busy,
                loading = state.busy,
            )
        }
    }
}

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
private fun Browser4Empty(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, error: Boolean = false, action: (@Composable () -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][if (error) danger else textTertiary], modifier = Modifier.size(28.dp))
        Text(title, style = Theme[typography][label], color = Theme[colors][text], textAlign = TextAlign.Center)
        Text(body, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
        action?.invoke()
    }
}

/** The pane's place when its browser is in a window of its own: say so, and Dock to bring it back. */
@Composable
internal fun Browser4PoppedOutNote(botName: String, onDock: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.End,
        ) { IconButton(Lucide.X, stringResource(Res.string.browser4_close), onClick = onClose) }
        Browser4Empty(Lucide.PictureInPicture2, stringResource(Res.string.browser4_popped_out, botName), stringResource(Res.string.browser4_popped_out_body)) {
            Button(stringResource(Res.string.browser4_dock), onClick = onDock, leadingIcon = Lucide.PanelRight, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
        }
    }
}

/** The sheet's handle: a short bar to tap, under the sheet, that folds or unfolds it. */
@Composable
internal fun Browser4SheetHandle(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(40.dp).height(5.dp).clip(CircleShape).background(Theme[colors][textTertiary].fade(0.6f)))
    }
}
