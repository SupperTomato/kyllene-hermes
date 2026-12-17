package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Puzzle
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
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
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.gateways.savedLabel
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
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

/** The page's layout apart from its view model: the header, the tab bar and the open tab. */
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
        SubpageHeader(
            stringResource(Res.string.app_page_magpie),
            onBack = onBack,
            subtitle = listOfNotNull(stringResource(state.tab.label), place).joinToString(" · "),
        ) {
            IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.magpie_refresh), onClick = onRefresh)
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

/** The groups as a switch, the open group's tabs as chips under it (scrolling sideways), then the tab's hint. */
@Composable
private fun MagpieTabBar(tab: MagpieTab, onSelect: (MagpieTab) -> Unit, onSelectGroup: (MagpieGroup) -> Unit) {
    val groupNames = MagpieGroup.entries.associateWith { stringResource(it.label) }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SegmentedControl(
            options = MagpieGroup.entries,
            selected = tab.group,
            onSelect = onSelectGroup,
            optionLabel = { groupNames.getValue(it) },
            modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 420.dp).fillMaxWidth(),
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MagpieTab.of(tab.group).forEach { each ->
                Chip(text = stringResource(each.label), selected = each == tab, onClick = { onSelect(each) })
            }
        }
        Text(
            stringResource(tab.hint),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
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
