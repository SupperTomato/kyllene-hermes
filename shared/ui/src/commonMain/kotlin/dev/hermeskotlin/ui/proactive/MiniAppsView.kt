package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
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
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.WandSparkles
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.chat.DraftStart
import dev.hermeskotlin.core.proactive.ProactiveMiniApp
import dev.hermeskotlin.core.proactive.ProactiveMiniAppStore
import dev.hermeskotlin.core.proactive.proactiveHtmlApp
import dev.hermeskotlin.core.proactive.proactiveRemixPrompt
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Saved mini-apps: single-file HTML apps the agent wrote, kept on this device. Run opens one full screen in a locked
 * WebView (phone); Pin asks the launcher for an icon; Network lets one app reach the internet (off by default);
 * Remix asks the agent for a change in a new chat, and the new version is saved over it from the reply's menu while
 * the earlier versions stay.
 */
@Composable
internal fun MiniAppsView(opener: ProactiveOpener) {
    val store = remember { proactiveKoin<ProactiveMiniAppStore>() } ?: return ProactiveNote(stringResource(Res.string.proactive_unavailable))
    val platform = remember { proactiveKoin<ProactivePlatform>() }
    val apps = store.apps.collectAsState().value
    val scope = rememberCoroutineScope()
    var remixing by remember { mutableStateOf<ProactiveMiniApp?>(null) }
    var deleting by remember { mutableStateOf<ProactiveMiniApp?>(null) }
    var pinFailed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { store.load() }
    Column(Modifier.fillMaxSize().verticalScrollWithBar().then(TodayListPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (platform == null) Text(stringResource(Res.string.proactive_apps_phone_only), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        if (pinFailed) Text(stringResource(Res.string.proactive_apps_pin_failed), style = Theme[typography][bodySmall], color = Theme[colors][warning])
        when {
            apps == null -> Spinner()
            apps.isEmpty() -> ProactiveNote(stringResource(Res.string.proactive_apps_none), stringResource(Res.string.proactive_apps_none_detail))
            else -> for (app in apps) MiniAppCard(
                app,
                canRun = platform != null,
                onRun = { platform?.runApp(app.id) },
                onPin = { pinFailed = platform?.pinApp(app.id, app.title) != true },
                onNetwork = { on -> scope.launch { store.update(app.id) { it.copy(network = on) } } },
                onVersion = { v -> scope.launch { store.update(app.id) { it.copy(current = v) } } },
                onRemix = { remixing = app },
                onDelete = { deleting = app },
            )
        }
    }
    remixing?.let { app ->
        val change = remember(app.id) { TextFieldState() }
        Dialog(
            visible = true,
            onDismissRequest = { remixing = null },
            title = stringResource(Res.string.proactive_apps_remix_title, app.title),
            message = stringResource(Res.string.proactive_apps_remix_detail),
            actions = {
                Button(stringResource(Res.string.proactive_cancel), onClick = { remixing = null }, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.proactive_apps_remix_send), enabled = change.text.isNotBlank(), onClick = {
                    val asked = change.text.toString()
                    remixing = null
                    scope.launch {
                        val html = store.html(app) ?: return@launch
                        opener.open(app.profile, null, app.title, ComposeDraft(proactiveRemixPrompt(app.title, asked, html), start = DraftStart.Send))
                        change.clearText()
                    }
                })
            },
        ) { TextField(change, label = stringResource(Res.string.proactive_apps_remix_label), singleLine = false, maxLines = 5, autofocus = true) }
    }
    deleting?.let { app ->
        Dialog(
            visible = true,
            onDismissRequest = { deleting = null },
            title = stringResource(Res.string.proactive_apps_delete_title, app.title),
            message = stringResource(Res.string.proactive_apps_delete_detail),
            actions = {
                Button(stringResource(Res.string.proactive_cancel), onClick = { deleting = null }, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.proactive_delete), variant = ButtonVariant.Danger, onClick = {
                    deleting = null
                    scope.launch { store.delete(app.id) }
                })
            },
        )
    }
}

@Composable
private fun MiniAppCard(
    app: ProactiveMiniApp,
    canRun: Boolean,
    onRun: () -> Unit,
    onPin: () -> Unit,
    onNetwork: (Boolean) -> Unit,
    onVersion: (Int) -> Unit,
    onRemix: () -> Unit,
    onDelete: () -> Unit,
) {
    ProactiveCard(app.title) {
        app.description?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
        if (app.versions.size > 1) {
            Text(stringResource(Res.string.proactive_apps_versions), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                app.versions.forEachIndexed { i, at ->
                    Chip(messageTime(at / 1000.0, uses24HourClock()), selected = app.current == i, onClick = { onVersion(i) })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(if (app.network) Res.string.proactive_apps_network_on else Res.string.proactive_apps_network_off),
                style = Theme[typography][caption],
                color = Theme[colors][if (app.network) warning else textTertiary],
                modifier = Modifier.weight(1f),
            )
            Chip(stringResource(if (app.network) Res.string.proactive_apps_network_block else Res.string.proactive_apps_network_allow), selected = app.network, onClick = { onNetwork(!app.network) })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(stringResource(Res.string.proactive_apps_run), onClick = onRun, size = ButtonSize.Small, enabled = canRun, leadingIcon = Lucide.Play)
            if (canRun) Button(stringResource(Res.string.proactive_apps_pin), onClick = onPin, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Pin)
            Button(stringResource(Res.string.proactive_apps_remix), onClick = onRemix, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.WandSparkles)
            Button(stringResource(Res.string.proactive_delete), onClick = onDelete, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.Trash2)
        }
    }
}

/**
 * The reply menu's "Save as mini-app" when the reply holds one whole HTML app; "Save as a new version of …" when an
 * app of that name is saved already (a remix coming back). Saving says where it went, with Run on a phone.
 */
@Composable
internal fun miniAppReplyItems(text: String): List<RowMenuItem> {
    val found = remember(text) { proactiveHtmlApp(text) } ?: return emptyList()
    val store = remember { proactiveKoin<ProactiveMiniAppStore>() } ?: return emptyList()
    val platform = remember { proactiveKoin<ProactivePlatform>() }
    val chat = LocalProactiveChat.current
    val scope = rememberCoroutineScope()
    val apps = store.apps.collectAsState().value
    LaunchedEffect(Unit) { if (apps == null) store.load() }
    var saved by remember { mutableStateOf<ProactiveMiniApp?>(null) }
    val existing = apps?.firstOrNull { it.title == found.title }
    saved?.let { app ->
        Dialog(
            visible = true,
            onDismissRequest = { saved = null },
            title = stringResource(Res.string.proactive_apps_saved_title, app.title),
            message = stringResource(Res.string.proactive_apps_saved_detail),
            actions = {
                Button(stringResource(Res.string.proactive_close), onClick = { saved = null }, variant = ButtonVariant.Ghost)
                if (platform != null) Button(stringResource(Res.string.proactive_apps_run), onClick = {
                    saved = null
                    platform.runApp(app.id)
                })
            },
        )
    }
    val saveLabel = if (existing != null) stringResource(Res.string.proactive_apps_save_version, existing.title) else stringResource(Res.string.proactive_apps_save)
    return listOf(
        RowMenuItem(saveLabel, if (existing != null) Lucide.Globe else Lucide.AppWindow) {
            scope.launch {
                saved = if (existing != null) store.addVersion(existing.id, found.html)
                else store.add(found, chat?.gateway?.value, chat?.profile, chat?.sessionId)
            }
        },
    )
}
