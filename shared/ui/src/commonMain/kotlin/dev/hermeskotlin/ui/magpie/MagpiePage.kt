package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Puzzle
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.ui.clearOfWindowControls
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.gateways.savedLabel
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * The Magpie page: the desktop Magpie page's eighteen tabs, read from the same plugin on the gateway (magpie-stats),
 * so the phone needs no Magpie key and works wherever it reaches Hermes.
 */
@Composable
internal fun MagpiePage(
    gateway: SavedGateway,
    profile: String?,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    viewModel: MagpieViewModel = koinViewModel(),
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    LaunchedEffect(gateway, profile) { viewModel.bind(gateway, profile) }
    // Consume before the callback: the view model outlives the screen, so a stale flag must not bounce the next
    // mount after signing in again.
    LaunchedEffect(state.sessionExpired) {
        if (state.sessionExpired) {
            viewModel.consumeSessionExpired()
            onSessionExpired()
        }
    }
    CompositionLocalProvider(LocalMagpie provides viewModel) {
        MagpieView(
            state,
            place = gateway.savedLabel(),
            onBack = onBack,
            onSelect = viewModel::select,
            onSelectGroup = viewModel::selectGroup,
            onRefresh = viewModel::refreshAll,
        )
    }
}

/**
 * The page's layout apart from its view model: Luna's page bar (Back, the title in Sora with the gateway under it,
 * Refresh), the tab bar, and the open tab.
 */
@Composable
internal fun MagpieView(
    state: MagpieUiState,
    onBack: () -> Unit,
    onSelect: (MagpieTab) -> Unit,
    onSelectGroup: (MagpieGroup) -> Unit,
    onRefresh: () -> Unit,
    place: String? = null,
    content: @Composable (MagpieTab) -> Unit = { MagpieTabContent(it) },
) {
    Column(Modifier.fillMaxSize()) {
        MagpiePageBar(stringResource(Res.string.app_page_magpie), place, onBack) {
            IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.magpie_refresh), onClick = onRefresh, tint = Theme[colors][textSecondary])
        }
        if (state.installed == false) {
            EmptyState(Lucide.Puzzle, stringResource(Res.string.magpie_not_installed), stringResource(Res.string.magpie_not_installed_detail)) {
                Button(stringResource(Res.string.magpie_retry), onClick = onRefresh, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
            }
            return@Column
        }
        MagpieTabBar(state.tab, onSelect, onSelectGroup)
        Box(Modifier.weight(1f).fillMaxWidth()) { content(state.tab) }
    }
}

/**
 * The page's top bar, as Luna's pages have it (Settings' LunaPageBar): Back, the title in Sora, then [actions]; the
 * gateway's name ([place]) quietly under the title.
 */
@Composable
internal fun MagpiePageBar(title: String, place: String?, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clearOfWindowControls().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Lucide.ArrowLeft, contentDescription = stringResource(Res.string.common_back), onClick = onBack, tint = Theme[colors][textSecondary])
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                title,
                style = Theme[typography][dev.hermeskotlin.designsystem.title],
                color = Theme[colors][dev.hermeskotlin.designsystem.text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (place != null) {
                Text(
                    place,
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/**
 * The groups as a switch, the open group's tabs as Luna's filter chips under it (scrolling sideways, the open one
 * kept in view), then the tab's hint.
 */
@Composable
private fun MagpieTabBar(tab: MagpieTab, onSelect: (MagpieTab) -> Unit, onSelectGroup: (MagpieGroup) -> Unit) {
    val groupNames = MagpieGroup.entries.associateWith { stringResource(it.label) }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        SegmentedControl(
            options = MagpieGroup.entries,
            selected = tab.group,
            onSelect = onSelectGroup,
            optionLabel = { groupNames.getValue(it) },
            modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 420.dp).fillMaxWidth(),
        )
        val scroll = key(tab.group) { rememberScrollState() }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp).magpieEdgeFade(scroll).horizontalScroll(scroll).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MagpieTab.of(tab.group).forEach { each ->
                key(each) {
                    val selected = each == tab
                    Chip(
                        text = stringResource(each.label),
                        selected = selected,
                        onClick = { onSelect(each) },
                        modifier = if (selected) Modifier.revealMagpieChip() else Modifier,
                    )
                }
            }
        }
        Text(
            stringResource(tab.hint),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textTertiary],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp),
        )
    }
}

@Composable
private fun Modifier.revealMagpieChip(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val size = remember { mutableStateOf(IntSize.Zero) }
    val gutter = with(LocalDensity.current) { MagpieEdgeFadeWidth.toPx() }
    // Request once per selection, after placement. Include room for the edge fade.
    LaunchedEffect(requester) {
        val laidOut = snapshotFlow { size.value }.first { it.width > 0 }
        requester.bringIntoView(Rect(-gutter, 0f, laidOut.width + gutter, laidOut.height.toFloat()))
    }
    return bringIntoViewRequester(requester).onGloballyPositioned { size.value = it.size }
}

/** The open tab. Each lives in its own file, `Magpie<Tab>Tab.kt`. */
@Composable
internal fun MagpieTabContent(tab: MagpieTab) {
    when (tab) {
        MagpieTab.Overview -> MagpieOverviewTab()
        MagpieTab.Live -> MagpieLiveTab()
        MagpieTab.Traffic -> MagpieTrafficTab()
        MagpieTab.Models -> MagpieModelsTab()
        MagpieTab.Chats -> MagpieChatsTab()
        MagpieTab.Context -> MagpieContextTab()
        MagpieTab.Requests -> MagpieRequestsTab()
        MagpieTab.Quotas -> MagpieQuotasTab()
        MagpieTab.Providers -> MagpieProvidersTab()
        MagpieTab.Routing -> MagpieRoutingTab()
        MagpieTab.Gateway -> MagpieGatewayTab()
        MagpieTab.Agents -> MagpieAgentsTab()
        MagpieTab.Tools -> MagpieToolsTab()
        MagpieTab.Library -> MagpieLibraryTab()
        MagpieTab.Privacy -> MagpiePrivacyTab()
        MagpieTab.Voice -> MagpieVoiceTab()
        MagpieTab.Playground -> MagpiePlaygroundTab()
        MagpieTab.Catalogue -> MagpieCatalogueTab()
    }
}

private val MagpieEdgeFadeWidth = 40.dp

/**
 * Fades a sideways-scrolling row out at whichever end has more to scroll to, so a cut chip reads as "more this way"
 * rather than as clipped. Only the row's own pixels are masked; no colour is added.
 */
internal fun Modifier.magpieEdgeFade(scroll: ScrollState, width: Dp = MagpieEdgeFadeWidth): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val w = width.toPx().coerceAtMost(size.width / 3)
        if (scroll.canScrollBackward) {
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = w), size = Size(w, size.height), blendMode = BlendMode.DstIn)
        }
        if (scroll.canScrollForward) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
                topLeft = Offset(size.width - w, 0f),
                size = Size(w, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }
