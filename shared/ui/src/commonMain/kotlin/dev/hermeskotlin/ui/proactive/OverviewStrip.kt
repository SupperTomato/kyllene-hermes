package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.proactive.ProactiveOverviewSource
import dev.hermeskotlin.core.proactive.ProactiveOverviews
import dev.hermeskotlin.core.proactive.ProactiveSummary
import dev.hermeskotlin.core.proactive.proactiveSummaryModel
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** What the strip above the chat list shows. */
internal data class OverviewStripState(
    val summary: ProactiveSummary? = null,
    val writing: Boolean = false,
)

/**
 * The summary across bots (Settings › Chat, off by default): a thin strip above the chat list that says in a few
 * sentences what matters across the chosen bots (what waits on the user first, then what got done, then what's
 * coming), with Play. Tapped, it opens to the whole text and "Ask for a new one". It is written again only when those
 * chats moved on, and no more than once in the chosen gap. [waiting] is what waits on the user in this profile's chats.
 */
@Composable
fun ProactiveOverviewStrip(gateway: GatewayUrl, profile: String?, waiting: List<String>, modifier: Modifier = Modifier) {
    val settingsStore = rememberProactiveSettingsStore() ?: return
    val settings = settingsStore.settings.collectAsState().value ?: return
    if (!settings.proactive.overview) return
    val overviews = remember { proactiveKoin<ProactiveOverviews>() } ?: return
    val bots = remember { proactiveKoin<BotsApi>() }
    val scope = rememberCoroutineScope()
    val reader = rememberProactiveReadAloud()
    var state by remember(gateway) { mutableStateOf(OverviewStripState()) }
    var open by remember { mutableStateOf(false) }
    val chosen = settings.proactive.overviewBots
    val gap = settings.proactive.overviewGapMinutes
    val waitingNow = if (settings.proactive.overviewWaiting) waiting else emptyList()

    suspend fun refresh(pressed: Boolean) {
        state = state.copy(writing = true)
        val roster = runCatching { bots?.roster()?.bots }.getOrNull().orEmpty()
        val sources = roster.filter { chosen.isEmpty() || it.name in chosen }
            .map { ProactiveOverviewSource(if (it.isDefault) null else it.name, it.label) }
            .ifEmpty { listOf(ProactiveOverviewSource(profile, profile ?: "Hermes")) }
        val summary = runCatching {
            overviews.refresh(
                gateway, sources, mapOf(profile.orEmpty() to waitingNow), gap, proactiveToday(),
                settings.proactiveSummaryModel(), profile, ::proactiveStamp, pressed,
            )
        }.getOrNull()
        state = OverviewStripState(summary ?: state.summary, writing = false)
    }
    LaunchedEffect(gateway, chosen, waitingNow) {
        state = state.copy(summary = overviews.kept(gateway))
        refresh(pressed = false)
    }
    OverviewStripView(
        state = state,
        open = open,
        onToggle = { open = !open },
        onAskAgain = { scope.launch { refresh(pressed = true) } },
        modifier = modifier,
        play = { text -> ProactivePlayButton(reader, OVERVIEW_KEY + gateway.value, text, gateway, profile) },
    )
}

@Composable
internal fun OverviewStripView(
    state: OverviewStripState,
    open: Boolean,
    onToggle: () -> Unit,
    onAskAgain: () -> Unit,
    modifier: Modifier = Modifier,
    play: @Composable (String) -> Unit = {},
) {
    val text = state.summary?.text
    if (text == null && !state.writing && state.summary?.problem != true) return
    Surface(modifier.fillMaxWidth()) {
        Column(Modifier.clickable(onClick = onToggle).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UnstyledIcon(Lucide.Sparkles, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(14.dp))
                val line = when {
                    text != null -> text
                    state.writing -> stringResource(Res.string.proactive_overview_writing)
                    else -> stringResource(Res.string.proactive_overview_failed)
                }
                Text(
                    line,
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][if (text != null) textSecondary else textTertiary],
                    maxLines = if (open) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                )
                if (state.writing) Spinner(Modifier.size(14.dp)) else if (text != null) play(text)
            }
            if (open) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val at = state.summary?.at?.takeIf { it > 0 }
                    if (at != null) {
                        Text(
                            stringResource(Res.string.proactive_overview_written, messageTime(at / 1000.0, uses24HourClock())),
                            style = Theme[typography][caption],
                            color = Theme[colors][textTertiary],
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Row(Modifier.weight(1f)) {}
                    }
                    Button(
                        stringResource(Res.string.proactive_overview_again),
                        onClick = onAskAgain,
                        size = ButtonSize.Small,
                        variant = ButtonVariant.Ghost,
                        enabled = !state.writing,
                    )
                }
            }
        }
    }
}

private const val OVERVIEW_KEY = "proactive-overview:"
