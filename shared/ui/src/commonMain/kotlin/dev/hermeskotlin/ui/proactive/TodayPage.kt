package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The Today page's tabs. */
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
 * Hub › Today: the proactive assistant in one place. The daily brief as cards, the check-ins, Home panels, saved
 * mini-apps, what the agent did, the ideas feed and the goals it tracks, one tab each.
 */
@Composable
fun ProactiveTodayPage(gateway: GatewayUrl, profile: String?, visible: Boolean, onBack: () -> Unit, opener: ProactiveOpener) {
    var tab by rememberSaveable { mutableStateOf(TodayTab.Brief.name) }
    Column(Modifier.fillMaxSize()) {
        SubpageHeader(stringResource(Res.string.proactive_today_title), onBack = onBack)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (entry in TodayTab.entries) Chip(stringResource(entry.label), selected = entry.name == tab, onClick = { tab = entry.name })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (visible) when (TodayTab.valueOf(tab)) {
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

/** A tab's empty or setup state: what it is, and what to do. */
@Composable
internal fun ProactiveNote(title: String, detail: String? = null, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        if (detail != null) Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        action?.invoke()
    }
}

/** A card on a tab: a surface with a heading line and its rows. */
@Composable
internal fun ProactiveCard(title: String? = null, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

/** The page's scrolling column of cards. */
internal val TodayListPadding = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp)
