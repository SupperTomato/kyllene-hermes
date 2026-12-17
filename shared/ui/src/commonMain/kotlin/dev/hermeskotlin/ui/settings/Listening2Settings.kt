@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Hourglass
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.VoicePause
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.Listening2
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Settings › Voice › Pause before sending: how long a pause ends a spoken turn, from 1.25 s to 8 s. */
@Composable
internal fun Listening2PauseRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val title = stringResource(Res.string.settings_voice_pause)
    val detail = stringResource(Res.string.settings_voice_pause_detail)
    val labels = VoicePause.entries.associateWith { stringResource(listening2PauseLabel(it)) }
    if (!settingShown(title, detail, *labels.values.toTypedArray())) return
    var open by remember { mutableStateOf(false) }
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        items = {
            for (pause in VoicePause.entries) {
                MenuChoice(labels.getValue(pause), Lucide.Hourglass, selected = pause == settings.voicePause, onClick = {
                    onUpdate { it.copy(voicePause = pause) }
                })
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = true }.padding(horizontal = 14.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(Lucide.Hourglass)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = Theme[typography][body], color = Theme[colors][text])
                Text(labels.getValue(settings.voicePause), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        }
    }
}

/** How a pause is named in the menu, with its seconds. */
internal fun listening2PauseLabel(pause: VoicePause): StringResource = when (pause) {
    VoicePause.Short -> Res.string.listen2_pause_short
    VoicePause.Normal -> Res.string.listen2_pause_normal
    VoicePause.Long -> Res.string.listen2_pause_long
    VoicePause.Patient -> Res.string.listen2_pause_patient
    VoicePause.VeryPatient -> Res.string.listen2_pause_very_patient
}

/**
 * Settings › Voice, round 2 of how dictation listens: the composer's mic gestures, the clean-up rules and what was heard
 * before them, learned and known words, and following the profile's submit mode. Starts with a divider. Rows reading the
 * app's stores (learned words, dictations as heard) show only where the app has them, never in a test without Koin.
 */
@Composable
internal fun Listening2Settings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!settings.dictation) return
    Divider()
    SwitchRow(
        title = stringResource(Res.string.listen2_gestures),
        detail = stringResource(Res.string.listen2_gestures_detail),
        checked = settings.listen2MicGestures,
        onCheckedChange = { on -> onUpdate { it.copy(listen2MicGestures = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.listen2_cleanup),
        detail = stringResource(Res.string.listen2_cleanup_detail),
        checked = settings.listen2CleanUp,
        onCheckedChange = { on -> onUpdate { it.copy(listen2CleanUp = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.listen2_learn),
        detail = stringResource(Res.string.listen2_learn_detail),
        checked = settings.listen2LearnWords,
        onCheckedChange = { on -> onUpdate { it.copy(listen2LearnWords = on) } },
    )
    LearnedWordsRow()
    Divider()
    KnownWordsRow(settings, onUpdate)
    HeardRows()
    Divider()
    SwitchRow(
        title = stringResource(Res.string.listen2_submit_mode),
        detail = stringResource(Res.string.listen2_submit_mode_detail),
        checked = settings.listen2FollowSubmitMode,
        onCheckedChange = { on -> onUpdate { it.copy(listen2FollowSubmitMode = on) } },
    )
}

/** How many words were learned, and Forget learned words; nothing before any are, or without the app's store. */
@Composable
private fun LearnedWordsRow() {
    val vocabulary = remember { Listening2.vocabulary() } ?: return
    LaunchedEffect(vocabulary) { vocabulary.load() }
    val learned by vocabulary.learned.collectAsState()
    if (learned.isEmpty()) return
    val scope = rememberCoroutineScope()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.listen2_learned_count, learned.size),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textTertiary],
            modifier = Modifier.weight(1f),
        )
        Button(
            stringResource(Res.string.listen2_forget),
            onClick = { scope.launch { vocabulary.forget() } },
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            leadingIcon = Lucide.Trash2,
        )
    }
}

/** Names and terms to know, typed comma-separated; saved once typing rests. */
@Composable
private fun KnownWordsRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val words = rememberTextFieldState(settings.listen2KnownWords)
    val saved by rememberUpdatedState(settings.listen2KnownWords)
    LaunchedEffect(words) {
        snapshotFlow { words.text.toString() }.distinctUntilChanged().debounce(LISTEN2_SETTLE_MS).collect { typed ->
            if (typed != saved) onUpdate { it.copy(listen2KnownWords = typed) }
        }
    }
    Field(stringResource(Res.string.listen2_known), detail = stringResource(Res.string.listen2_known_detail)) {
        TextField(words, Modifier.fillMaxWidth(), placeholder = stringResource(Res.string.listen2_known_placeholder))
    }
}

/** The last dictations the rules or learned words changed, as heard, each to copy; Clear forgets them. */
@Composable
private fun HeardRows() {
    val log = remember { Listening2.heardLog() } ?: return
    LaunchedEffect(log) { log.load() }
    val entries by log.entries.collectAsState()
    if (entries.isEmpty()) return
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    Divider()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.listen2_heard), style = Theme[typography][body], color = Theme[colors][text])
            Text(stringResource(Res.string.listen2_heard_detail, entries.size), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
    if (!open) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (entry in entries) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    entry.heard,
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    stringResource(Res.string.listen2_heard_copy),
                    onClick = { scope.launch { clipboard.setClipEntry(plainTextClipEntry(entry.heard)) } },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Copy,
                )
            }
        }
        Button(
            stringResource(Res.string.listen2_heard_clear),
            onClick = { scope.launch { log.clear() } },
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            leadingIcon = Lucide.Trash2,
        )
    }
}

/** How long typing rests before the known words are saved. */
private const val LISTEN2_SETTLE_MS = 400L
