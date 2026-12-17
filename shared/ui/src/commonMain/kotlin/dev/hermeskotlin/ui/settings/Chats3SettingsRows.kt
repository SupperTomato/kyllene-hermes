package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.PanelLeft
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.CHATS3_PAUSE_CHOICES
import dev.hermeskotlin.core.settings.Chats3Prefetch
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.stringResource

/**
 * Chats3's settings, under the chat's own rows: a fresh chat after a pause, the tabs and the session rail, private
 * profiles and (on a phone) the background refresh of chats. Each row starts with its divider.
 */
@Composable
internal fun Chats3SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val chats3 = settings.chats3
    Divider()
    Field(stringResource(Res.string.chats3_settings_pause), stringResource(Res.string.chats3_settings_pause_detail)) {
        val labels = CHATS3_PAUSE_CHOICES.associateWith { pauseLabel(it) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CHATS3_PAUSE_CHOICES.forEach { minutes ->
                Chip(
                    text = labels.getValue(minutes),
                    selected = chats3.freshAfterPauseMinutes == minutes,
                    onClick = { onUpdate { it.copy(chats3 = it.chats3.copy(freshAfterPauseMinutes = minutes)) } },
                )
            }
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.chats3_settings_tabs),
        detail = stringResource(Res.string.chats3_settings_tabs_detail),
        checked = chats3.chatTabs,
        onCheckedChange = { on -> onUpdate { it.copy(chats3 = it.chats3.copy(chatTabs = on)) } },
        icon = Lucide.Layers,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.chats3_settings_rail),
        detail = stringResource(Res.string.chats3_settings_rail_detail),
        checked = chats3.sessionRail,
        onCheckedChange = { on -> onUpdate { it.copy(chats3 = it.chats3.copy(sessionRail = on)) } },
        icon = Lucide.PanelLeft,
    )
    Divider()
    Field(stringResource(Res.string.chats3_settings_private), stringResource(Res.string.chats3_settings_private_detail)) {
        val typed = remember { TextFieldState(chats3.privateProfiles.joinToString(", ")) }
        LaunchedEffect(typed) {
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            snapshotFlow { typed.text.toString() }.drop(1).debounce(600).collect { text ->
                val names = text.split(',', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                onUpdate { it.copy(chats3 = it.chats3.copy(privateProfiles = names)) }
            }
        }
        TextField(state = typed, placeholder = stringResource(Res.string.chats3_settings_private_placeholder))
    }
    if (!isDesktop) {
        val policyLabels = Chats3Prefetch.entries.associateWith { prefetchLabel(it) }
        Divider()
        Field(stringResource(Res.string.chats3_settings_prefetch_wifi), stringResource(Res.string.chats3_settings_prefetch_detail)) {
            PolicyChips(settings.chats3Prefetch.wifi, policyLabels) { p -> onUpdate { it.copy(chats3Prefetch = it.chats3Prefetch.copy(wifi = p)) } }
        }
        Divider()
        Field(stringResource(Res.string.chats3_settings_prefetch_mobile), null) {
            PolicyChips(settings.chats3Prefetch.mobile, policyLabels) { p -> onUpdate { it.copy(chats3Prefetch = it.chats3Prefetch.copy(mobile = p)) } }
        }
    }
}

@Composable
private fun PolicyChips(selected: Chats3Prefetch, labels: Map<Chats3Prefetch, String>, onSelect: (Chats3Prefetch) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chats3Prefetch.entries.forEach { policy ->
            Chip(text = labels.getValue(policy), selected = selected == policy, onClick = { onSelect(policy) })
        }
    }
}

@Composable
private fun pauseLabel(minutes: Int): String = when {
    minutes <= 0 -> stringResource(Res.string.chats3_off)
    minutes < 60 -> stringResource(Res.string.chats3_minutes, minutes)
    else -> stringResource(Res.string.chats3_hours, minutes / 60)
}

@Composable
private fun prefetchLabel(policy: Chats3Prefetch): String = stringResource(
    when (policy) {
        Chats3Prefetch.Off -> Res.string.chats3_off
        Chats3Prefetch.Pinned -> Res.string.chats3_prefetch_pinned
        Chats3Prefetch.PinnedAndRecent -> Res.string.chats3_prefetch_pinned_recent
    },
)
