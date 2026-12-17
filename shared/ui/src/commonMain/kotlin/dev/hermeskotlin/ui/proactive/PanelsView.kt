package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.PinOff
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.proactive.ProactivePanel
import dev.hermeskotlin.core.proactive.ProactivePanelSource
import dev.hermeskotlin.core.proactive.ProactivePanelsReader
import dev.hermeskotlin.core.proactive.ProactivePanelsResult
import dev.hermeskotlin.core.proactive.ProactiveStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Home panels: the tiles agents, skills and cron jobs publish (a stat with its trend, a list, a table, text or a
 * progress bar), each with when it was updated, dimmed once stale. One can be pinned to the home-screen panel widget.
 * Where they come from is chosen under the gear: the home-dashboard plugin, a gateway folder, or a web address.
 */
@Composable
internal fun PanelsView(gateway: GatewayUrl) {
    val reader = remember { proactiveKoin<ProactivePanelsReader>() } ?: return ProactiveNote(stringResource(Res.string.proactive_unavailable))
    val store = remember { proactiveKoin<ProactiveStore>() }
    val platform = remember { proactiveKoin<ProactivePlatform>() }
    val settingsStore = rememberProactiveSettingsStore()
    val settings = settingsStore?.settings?.value?.proactive ?: dev.hermeskotlin.core.proactive.ProactiveSettings()
    val scope = rememberCoroutineScope()
    var result by remember(gateway) { mutableStateOf<ProactivePanelsResult?>(null) }
    var loads by remember { mutableIntStateOf(0) }
    var setup by remember { mutableStateOf(false) }
    LaunchedEffect(gateway, loads, settings.panelSource, settings.panelFolder, settings.panelUrl) {
        result = null
        val got = reader.read(gateway, settings.panelSource, settings.panelFolder, settings.panelUrl, store?.panelToken())
        result = got
        val pinned = (got as? ProactivePanelsResult.Loaded)?.panels?.firstOrNull { it.id == settings.pinnedPanel }
        if (pinned != null && store != null) {
            store.updateWidget { it.copy(panel = pinned, panelAt = proactiveNow()) }
            platform?.refreshWidgets()
        }
    }
    Column(Modifier.fillMaxSize().verticalScrollWithBar().then(TodayListPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                when ((result as? ProactivePanelsResult.Loaded)?.from) {
                    ProactivePanelSource.Plugin -> stringResource(Res.string.proactive_panels_from_plugin)
                    ProactivePanelSource.Folder -> stringResource(Res.string.proactive_panels_from_folder, settings.panelFolder)
                    ProactivePanelSource.Url -> stringResource(Res.string.proactive_panels_from_url)
                    else -> ""
                },
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                modifier = Modifier.weight(1f),
            )
            IconButton(Lucide.Settings2, contentDescription = stringResource(Res.string.proactive_panels_source), onClick = { setup = !setup })
            IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.proactive_refresh), onClick = { loads++ })
        }
        if (setup && settingsStore != null) PanelSourceCard(settings, onSave = { change, token ->
            scope.launch {
                settingsStore.update { it.copy(proactive = change(it.proactive)) }
                if (token != null) store?.setPanelToken(token)
                setup = false
                loads++
            }
        })
        when (val r = result) {
            null -> Spinner()
            ProactivePanelsResult.NoSource -> ProactiveNote(
                stringResource(Res.string.proactive_panels_none),
                stringResource(Res.string.proactive_panels_none_detail),
            ) { Button(stringResource(Res.string.proactive_panels_setup), onClick = { setup = true }, size = ButtonSize.Small, variant = ButtonVariant.Secondary) }
            is ProactivePanelsResult.Failed -> ProactiveNote(stringResource(Res.string.proactive_panels_failed, r.message))
            is ProactivePanelsResult.Loaded -> if (r.panels.isEmpty()) {
                ProactiveNote(stringResource(Res.string.proactive_panels_empty), stringResource(Res.string.proactive_panels_none_detail))
            } else {
                PanelGrid(r.panels, settings.pinnedPanel, now = proactiveNow(), onPin = { panel ->
                    scope.launch {
                        val pin = if (settings.pinnedPanel == panel.id) null else panel.id
                        settingsStore?.update { it.copy(proactive = it.proactive.copy(pinnedPanel = pin)) }
                        store?.updateWidget { it.copy(panel = if (pin == null) null else panel, panelAt = proactiveNow()) }
                        platform?.refreshWidgets()
                    }
                })
            }
        }
    }
}

@Composable
internal fun PanelGrid(panels: List<ProactivePanel>, pinned: String?, now: Long, onPin: ((ProactivePanel) -> Unit)? = null) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (panel in panels) PanelTile(panel, pinned == panel.id, now, onPin)
    }
}

@Composable
private fun PanelTile(panel: ProactivePanel, pinned: Boolean, now: Long, onPin: ((ProactivePanel) -> Unit)?) {
    val links = LocalUriHandler.current
    val stale = panel.stale(now)
    val open = panel.url?.let { url -> { runCatching { links.openUri(url) }; Unit } }
    Surface(Modifier.widthIn(min = 150.dp, max = 340.dp).alpha(if (stale) 0.55f else 1f)) {
        Column(
            Modifier.then(if (open != null) Modifier.clickable(onClick = open) else Modifier).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(panel.title, style = Theme[typography][label], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (onPin != null) IconButton(
                    if (pinned) Lucide.PinOff else Lucide.Pin,
                    contentDescription = stringResource(if (pinned) Res.string.proactive_panels_unpin else Res.string.proactive_panels_pin),
                    onClick = { onPin(panel) },
                    iconSize = 14.dp,
                    tint = Theme[colors][if (pinned) accentText else textTertiary],
                )
            }
            panel.subtitle?.takeIf { panel.kind != "progress" }?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
            when (panel.kind) {
                "stat" -> Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(panel.value.orEmpty(), style = Theme[typography][display], color = Theme[colors][text])
                    panel.unit?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary]) }
                    panel.trend?.let { trend ->
                        val tint = when (panel.trendUp) { true -> success; false -> danger; null -> textTertiary }
                        Text(trend, style = Theme[typography][bodySmall], color = Theme[colors][tint])
                    }
                }
                "progress" -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val fraction = (panel.progress ?: 0.0).toFloat()
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Theme[colors][well])) {
                        Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(Theme[colors][accent]))
                    }
                    Text(panel.glance, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                }
                "list" -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (item in panel.items.take(8)) Row {
                        Text(item.label, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
                        item.value?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
                    }
                }
                "table" -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (panel.columns.isNotEmpty()) TableLine(panel.columns, header = true)
                    for (row in panel.rows.take(6)) TableLine(row, header = false)
                }
                else -> Text(panel.text.orEmpty(), style = Theme[typography][bodySmall], color = Theme[colors][text])
            }
            val footer = listOfNotNull(
                panel.updatedAt.takeIf { it > 0 }?.let { stringResource(Res.string.proactive_panels_updated, messageTime(it / 1000.0, uses24HourClock())) },
                stringResource(Res.string.proactive_panels_stale).takeIf { stale },
                panel.source,
                panel.profile,
            )
            if (footer.isNotEmpty()) Text(footer.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

@Composable
private fun TableLine(cells: List<String>, header: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (cell in cells) Text(
            cell,
            style = Theme[typography][if (header) caption else bodySmall],
            color = Theme[colors][if (header) textTertiary else text],
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PanelSourceCard(
    settings: dev.hermeskotlin.core.proactive.ProactiveSettings,
    onSave: ((dev.hermeskotlin.core.proactive.ProactiveSettings) -> dev.hermeskotlin.core.proactive.ProactiveSettings, String?) -> Unit,
) {
    var source by remember { mutableStateOf(settings.panelSource) }
    val folder = remember { TextFieldState(settings.panelFolder) }
    val url = remember { TextFieldState(settings.panelUrl) }
    val token = remember { TextFieldState() }
    val names = mapOf(
        ProactivePanelSource.Auto to stringResource(Res.string.proactive_panels_auto),
        ProactivePanelSource.Plugin to stringResource(Res.string.proactive_panels_plugin),
        ProactivePanelSource.Folder to stringResource(Res.string.proactive_panels_folder),
        ProactivePanelSource.Url to stringResource(Res.string.proactive_panels_url),
    )
    ProactiveCard(stringResource(Res.string.proactive_panels_source)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (entry in ProactivePanelSource.entries) Chip(names.getValue(entry), selected = source == entry, onClick = { source = entry })
        }
        if (source == ProactivePanelSource.Auto || source == ProactivePanelSource.Folder) {
            TextField(folder, label = stringResource(Res.string.proactive_panels_folder_label))
        }
        if (source == ProactivePanelSource.Url) {
            TextField(url, label = stringResource(Res.string.proactive_panels_url_label), placeholder = "https://")
            TextField(token, label = stringResource(Res.string.proactive_panels_token_label), password = true, supportingText = stringResource(Res.string.proactive_panels_token_detail))
        }
        Button(stringResource(Res.string.proactive_save), size = ButtonSize.Small, onClick = {
            val typedToken = token.text.toString().takeIf { it.isNotBlank() }
            onSave({ it.copy(panelSource = source, panelFolder = folder.text.toString().trim().ifBlank { it.panelFolder }, panelUrl = url.text.toString().trim()) }, typedToken)
        })
    }
    LaunchedEffect(Unit) { folder.setTextAndPlaceCursorAtEnd(settings.panelFolder) }
}
