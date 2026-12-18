package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.HANDSFREE4_ASIDE_QUIET_CHOICES
import dev.hermeskotlin.core.settings.Handsfree4Settings
import dev.hermeskotlin.core.voice.Handsfree4Platform
import dev.hermeskotlin.core.voice.handsfree.VoiceMatcher
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port4_handsfree4_aside_judge
import dev.hermeskotlin.ui.resources.port4_handsfree4_aside_judge_detail
import dev.hermeskotlin.ui.resources.port4_handsfree4_aside_quiet
import dev.hermeskotlin.ui.resources.port4_handsfree4_aside_quiet_detail
import dev.hermeskotlin.ui.resources.port4_handsfree4_asides
import dev.hermeskotlin.ui.resources.port4_handsfree4_asides_detail
import dev.hermeskotlin.ui.resources.port4_handsfree4_group
import dev.hermeskotlin.ui.resources.port4_handsfree4_minutes
import dev.hermeskotlin.ui.resources.port4_handsfree4_mmhm
import dev.hermeskotlin.ui.resources.port4_handsfree4_mmhm_detail
import dev.hermeskotlin.ui.resources.port4_handsfree4_own_voice
import dev.hermeskotlin.ui.resources.port4_handsfree4_own_voice_detail
import dev.hermeskotlin.ui.resources.port4_handsfree4_own_voice_needs_print
import dev.hermeskotlin.ui.resources.port4_handsfree4_quiet
import dev.hermeskotlin.ui.resources.port4_handsfree4_quiet_allow
import dev.hermeskotlin.ui.resources.port4_handsfree4_quiet_detail
import dev.hermeskotlin.ui.resources.port4_handsfree4_quiet_needs_access
import dev.hermeskotlin.ui.resources.port4_handsfree4_review
import dev.hermeskotlin.ui.resources.port4_handsfree4_review_detail
import dev.hermeskotlin.ui.resources.port4_handsfree4_seconds
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/*
 * Settings › Voice › Voice chat › Hands-free calls (handsfree4): the own-voice gate, room asides and their quick check,
 * quiet notifications during a call, the "mm-hm", and the memory review after a call. Called with one line from
 * LunaSettingsPages.kt. Every switch starts off and says what it does and what it sends.
 */

private fun AppSettings.withHandsfree4(change: Handsfree4Settings.() -> Handsfree4Settings): AppSettings = copy(handsfree4 = handsfree4.change())

/** The group, with what this device has: Voice Match's print and Do Not Disturb access (phone only). */
@Composable
internal fun Handsfree4SettingsGroup(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val matcher = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<VoiceMatcher>() }.getOrNull() }
    val enrolled = matcher?.enrolled?.collectAsState()?.value
    val access = Handsfree4Platform.dndAccess
    var granted by remember { mutableStateOf(runCatching { access?.granted() }.getOrNull()) }
    // Access is given in Android's own settings: looked at again while the switch waits on it.
    if (access != null && settings.handsfree4.quietNotificationsInCall && granted != true) {
        LaunchedEffect(access) {
            while (true) {
                granted = runCatching { access.granted() }.getOrNull()
                if (granted == true) break
                delay(1_500)
            }
        }
    }
    LunaGroup(stringResource(Res.string.port4_handsfree4_group)) {
        Handsfree4SettingsBody(
            settings = settings,
            onUpdate = onUpdate,
            voicePrint = enrolled,
            dndGranted = if (access == null) null else granted == true,
            onAskDnd = { runCatching { access?.ask() } },
        )
    }
}

/**
 * The rows, drawn from what's given: [voicePrint] null where this build has no Voice Match (the row is hidden),
 * [dndGranted] null where Do Not Disturb can't be set (desktop: the row is hidden).
 */
@Composable
internal fun Handsfree4SettingsBody(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    voicePrint: Boolean?,
    dndGranted: Boolean?,
    onAskDnd: () -> Unit,
) {
    val h = settings.handsfree4
    if (voicePrint != null) {
        SwitchRow(
            title = stringResource(Res.string.port4_handsfree4_own_voice),
            detail = stringResource(Res.string.port4_handsfree4_own_voice_detail),
            checked = h.ownVoiceGate,
            onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(ownVoiceGate = on) } } },
        )
        if (h.ownVoiceGate && !voicePrint) Handsfree4Note(stringResource(Res.string.port4_handsfree4_own_voice_needs_print))
        Divider()
    }
    SwitchRow(
        title = stringResource(Res.string.port4_handsfree4_asides),
        detail = stringResource(Res.string.port4_handsfree4_asides_detail),
        checked = h.roomAsides,
        onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(roomAsides = on) } } },
    )
    if (h.roomAsides) {
        Divider()
        val seconds = stringResource(Res.string.port4_handsfree4_seconds, 0)
        val labels = HANDSFREE4_ASIDE_QUIET_CHOICES.associateWith { quietLabel(it) }
        Field(stringResource(Res.string.port4_handsfree4_aside_quiet), detail = stringResource(Res.string.port4_handsfree4_aside_quiet_detail)) {
            SegmentedControl(
                options = HANDSFREE4_ASIDE_QUIET_CHOICES,
                selected = h.asideQuietSeconds.takeIf { it in HANDSFREE4_ASIDE_QUIET_CHOICES } ?: HANDSFREE4_ASIDE_QUIET_CHOICES[1],
                onSelect = { s -> onUpdate { it.withHandsfree4 { copy(asideQuietSeconds = s) } } },
                optionLabel = { labels[it] ?: seconds },
            )
        }
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port4_handsfree4_aside_judge),
            detail = stringResource(Res.string.port4_handsfree4_aside_judge_detail),
            checked = h.asideJudge,
            onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(asideJudge = on) } } },
        )
    }
    if (dndGranted != null) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port4_handsfree4_quiet),
            detail = stringResource(Res.string.port4_handsfree4_quiet_detail),
            checked = h.quietNotificationsInCall,
            onCheckedChange = { on ->
                onUpdate { it.withHandsfree4 { copy(quietNotificationsInCall = on) } }
                // Asked for when it's turned on, never before.
                if (on && !dndGranted) onAskDnd()
            },
        )
        if (h.quietNotificationsInCall && !dndGranted) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.port4_handsfree4_quiet_needs_access), style = Theme[typography][bodySmall], color = Theme[colors][warning])
                Button(stringResource(Res.string.port4_handsfree4_quiet_allow), onClick = onAskDnd, size = ButtonSize.Small, variant = ButtonVariant.Primary)
            }
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_handsfree4_mmhm),
        detail = stringResource(Res.string.port4_handsfree4_mmhm_detail),
        checked = h.backchannel,
        onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(backchannel = on) } } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_handsfree4_review),
        detail = stringResource(Res.string.port4_handsfree4_review_detail),
        checked = h.memoryReview,
        onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(memoryReview = on) } } },
    )
}

@Composable
private fun quietLabel(seconds: Int): String =
    if (seconds % 60 == 0) stringResource(Res.string.port4_handsfree4_minutes, seconds / 60) else stringResource(Res.string.port4_handsfree4_seconds, seconds)

@Composable
private fun Handsfree4Note(note: String) {
    Text(
        note,
        style = Theme[typography][bodySmall],
        color = Theme[colors][warning],
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
    )
}
