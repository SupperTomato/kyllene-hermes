package dev.hermeskotlin.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChartColumn
import com.composables.icons.lucide.ChartPie
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Wrench
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.CapabilitiesPage
import dev.hermeskotlin.ui.sessions.InsightsPage
import dev.hermeskotlin.ui.sessions.SkillsHubPage
import dev.hermeskotlin.ui.sessions.SkillsHubViewModel
import dev.hermeskotlin.ui.sessions.SubscriptionUsagePage
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** The two halves of Insights & usage. */
enum class LunaInsightsTab { Insights, Usage }

/** The two halves of Skills & tools: the profile's own skills and tools, and the Skills Hub to add more from. */
enum class LunaSkillsTab { Yours, Hub }

/**
 * Insights & usage: one menu entry over InsightsPage and SubscriptionUsagePage (part H's), switched by a segmented
 * control under them. [onTab] hears which shows, so the app can reopen it there.
 */
@Composable
internal fun LunaInsightsUsageHost(
    gateway: SavedGateway,
    profile: String?,
    initial: LunaInsightsTab,
    visible: Boolean,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onOpenChat: (id: String, title: String?) -> Unit,
    onTab: (LunaInsightsTab) -> Unit = {},
) {
    var tab by rememberSaveable(initial) { mutableStateOf(initial) }
    val insights = stringResource(Res.string.luna_shell_seg_insights)
    val usage = stringResource(Res.string.luna_shell_seg_usage)
    LunaHostFrame(
        switch = {
            SegmentedControl(
                options = LunaInsightsTab.entries,
                selected = tab,
                onSelect = { tab = it; onTab(it) },
                optionLabel = { if (it == LunaInsightsTab.Insights) insights else usage },
                optionIcon = { if (it == LunaInsightsTab.Insights) Lucide.ChartColumn else Lucide.ChartPie },
            )
        },
    ) {
        when (tab) {
            LunaInsightsTab.Insights -> InsightsPage(gateway, profile, onBack = onBack, onSessionExpired = onSessionExpired, onOpenChat = onOpenChat)
            LunaInsightsTab.Usage -> SubscriptionUsagePage(gateway, profile, visible = visible, onBack = onBack)
        }
    }
}

/**
 * Skills & tools: one menu entry over the profile's skills and tools (CapabilitiesPage, with the skilltools pages
 * it opens) and the Skills Hub (SkillsHubPage), switched by a segmented control under them.
 */
@Composable
internal fun LunaSkillsToolsHost(
    gateway: SavedGateway,
    profile: String?,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(LunaSkillsTab.Yours) }
    val yours = stringResource(Res.string.luna_shell_seg_yours)
    val hub = stringResource(Res.string.luna_shell_seg_hub)
    LunaHostFrame(
        switch = {
            SegmentedControl(
                options = LunaSkillsTab.entries,
                selected = tab,
                onSelect = { tab = it },
                optionLabel = { if (it == LunaSkillsTab.Yours) yours else hub },
                optionIcon = { if (it == LunaSkillsTab.Yours) Lucide.Wrench else Lucide.Sparkles },
            )
        },
    ) {
        when (tab) {
            LunaSkillsTab.Yours -> CapabilitiesPage(gateway, profile, onBack = onBack, onSessionExpired = onSessionExpired)
            LunaSkillsTab.Hub -> {
                // The same hub the Yours side binds and installs through, so both agree on what's installed.
                val hubModel: SkillsHubViewModel = koinViewModel(key = "skills-hub-${profile ?: "default"}")
                SkillsHubPage(gateway, profile, profileLabel = null, onBack = { tab = LunaSkillsTab.Yours }, onSessionExpired = onSessionExpired, viewModel = hubModel)
            }
        }
    }
}

/** A hosted page over its [switch], which sits at the foot in a thumb's reach, a page's width at most. */
@Composable
private fun LunaHostFrame(switch: @Composable () -> Unit, page: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { page() }
        Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 420.dp).fillMaxWidth()) { switch() }
        }
    }
}
