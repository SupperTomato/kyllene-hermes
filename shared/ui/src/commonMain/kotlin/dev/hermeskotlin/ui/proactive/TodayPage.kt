package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.components.LunaTopBar
import dev.hermeskotlin.ui.inbox.LunaFeedHeader
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The Today page's panels, each opened from the overview's list. */
enum class TodayTab(val label: StringResource) {
    Brief(Res.string.proactive_tab_brief),
    CheckIns(Res.string.proactive_tab_checkins),
    Panels(Res.string.proactive_tab_panels),
    Apps(Res.string.proactive_tab_apps),
    Activity(Res.string.proactive_tab_activity),
    Ideas(Res.string.proactive_tab_ideas),
    Goals(Res.string.proactive_tab_goals),
}

/**
 * Today: the proactive assistant in one place (the mockup's Today). It opens on the overview: the date, tonight's moon,
 * the daily brief as cards, what's scheduled for the rest of today, the summary across bots, then the way into the
 * check-ins, goals, ideas, Home panels, saved mini-apps and what the agent did, each a page of its own (back returns
 * to the overview).
 */
@Composable
fun ProactiveTodayPage(gateway: GatewayUrl, profile: String?, visible: Boolean, onBack: () -> Unit, opener: ProactiveOpener) {
    // Null: the overview.
    var tab by rememberSaveable { mutableStateOf<String?>(null) }
    val open = tab?.let { name -> TodayTab.entries.firstOrNull { it.name == name } }
    PlatformBackHandler(enabled = visible && open != null) { tab = null }
    Column(Modifier.fillMaxSize()) {
        if (open == null) {
            TodayHeader(onBack)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (visible) TodayOverview(gateway, profile, opener, onOpen = { tab = it.name })
            }
        } else {
            LunaTopBar(stringResource(open.label), onBack = { tab = null })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (visible) when (open) {
                    TodayTab.Brief -> TodayBriefView(gateway, profile, opener)
                    TodayTab.CheckIns -> CheckInsView(gateway)
                    TodayTab.Panels -> PanelsView(gateway)
                    TodayTab.Apps -> MiniAppsView(opener)
                    TodayTab.Activity -> ActivityView(gateway, profile, opener)
                    TodayTab.Ideas -> IdeasView(gateway, profile, opener)
                    TodayTab.Goals -> GoalsView(gateway, opener)
                }
            }
        }
    }
}

@Composable
internal fun TodayHeader(onBack: () -> Unit) {
    LunaFeedHeader(stringResource(Res.string.proactive_today_title), onBack = onBack, subtitle = rememberTodayDate())
}

/** A tab's empty or setup state: what it is, and what to do. */
@Composable
internal fun ProactiveNote(title: String, detail: String? = null, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        if (detail != null) Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        action?.invoke()
    }
}

/** A card on a tab: glass, with a label line (and a [trailing] part) over its rows, content 24dp in from the screen. */
@Composable
internal fun ProactiveCard(title: String? = null, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel(title, Modifier.weight(1f))
                    trailing()
                }
            }
            content()
        }
    }
}

/** The page's scrolling column of cards. The shell reserves space for its own dock. */
internal val TodayListPadding = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp)
