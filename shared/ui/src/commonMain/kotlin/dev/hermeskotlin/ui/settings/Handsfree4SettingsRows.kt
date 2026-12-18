package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.composables.icons.lucide.ShieldCheck
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Coins
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.UnstyledIcon
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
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
 * [dndGranted] null where Do Not Disturb can't be set (desktop: the row is hidden). Grouped by when they act: who gets
 * heard, during the call, after it. Each row says what it does in one sentence, with the rest under More and any cost
 * on its own line; the asides' two settings sit under their switch.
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
    // ---- Who gets heard ----
    Hf4Subhead(stringResource(Res.string.p6_hf4_who))
    if (voicePrint != null) {
        Hf4Switch(
            title = stringResource(Res.string.port4_handsfree4_own_voice),
            short = stringResource(Res.string.p6_hf4_own_voice_short),
            more = stringResource(Res.string.port4_handsfree4_own_voice_detail),
            checked = h.ownVoiceGate,
            onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(ownVoiceGate = on) } } },
        )
        if (h.ownVoiceGate && !voicePrint) Handsfree4Note(stringResource(Res.string.port4_handsfree4_own_voice_needs_print))
        Divider()
    }
    Hf4Switch(
        title = stringResource(Res.string.port4_handsfree4_asides),
        short = stringResource(Res.string.p6_hf4_asides_short),
        more = stringResource(Res.string.port4_handsfree4_asides_detail),
        checked = h.roomAsides,
        onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(roomAsides = on) } } },
    )
    if (h.roomAsides) {
        Hf4Nested {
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
            Hf4Switch(
                title = stringResource(Res.string.port4_handsfree4_aside_judge),
                short = stringResource(Res.string.p6_hf4_judge_short),
                more = stringResource(Res.string.port4_handsfree4_aside_judge_detail),
                cost = stringResource(Res.string.p6_hf4_judge_cost),
                checked = h.asideJudge,
                onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(asideJudge = on) } } },
            )
        }
    }
    // ---- During the call ----
    Divider()
    Hf4Subhead(stringResource(Res.string.p6_hf4_during))
    if (dndGranted != null) {
        Hf4Switch(
            title = stringResource(Res.string.port4_handsfree4_quiet),
            short = stringResource(Res.string.p6_hf4_quiet_short),
            more = stringResource(Res.string.port4_handsfree4_quiet_detail),
            checked = h.quietNotificationsInCall,
            onCheckedChange = { on ->
                onUpdate { it.withHandsfree4 { copy(quietNotificationsInCall = on) } }
                // Asked for when it's turned on, never before.
                if (on && !dndGranted) onAskDnd()
            },
        )
        when {
            // Said before the switch is turned on, so the system screen that follows isn't a surprise.
            !dndGranted && !h.quietNotificationsInCall -> Handsfree4Need(stringResource(Res.string.p6_hf4_dnd_needed), warn = false)
            !dndGranted -> Column(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Handsfree4Line(Lucide.TriangleAlert, stringResource(Res.string.port4_handsfree4_quiet_needs_access), Theme[colors][warning])
                Button(
                    stringResource(Res.string.port4_handsfree4_quiet_allow),
                    onClick = onAskDnd,
                    size = ButtonSize.Medium,
                    variant = ButtonVariant.Primary,
                    leadingIcon = Lucide.ShieldCheck,
                )
            }
        }
        Divider()
    }
    Hf4Switch(
        title = stringResource(Res.string.port4_handsfree4_mmhm),
        short = stringResource(Res.string.p6_hf4_mmhm_short),
        more = stringResource(Res.string.port4_handsfree4_mmhm_detail),
        checked = h.backchannel,
        onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(backchannel = on) } } },
    )
    // ---- After the call ----
    Divider()
    Hf4Subhead(stringResource(Res.string.p6_hf4_after))
    Hf4Switch(
        title = stringResource(Res.string.port4_handsfree4_review),
        short = stringResource(Res.string.p6_hf4_review_short),
        more = stringResource(Res.string.port4_handsfree4_review_detail),
        cost = stringResource(Res.string.p6_hf4_review_cost),
        checked = h.memoryReview,
        onCheckedChange = { on -> onUpdate { it.withHandsfree4 { copy(memoryReview = on) } } },
    )
}

@Composable
private fun quietLabel(seconds: Int): String =
    if (seconds % 60 == 0) stringResource(Res.string.port4_handsfree4_minutes, seconds / 60) else stringResource(Res.string.port4_handsfree4_seconds, seconds)

/** A small heading inside the card for one stage of the call. */
@Composable
private fun Hf4Subhead(words: String) {
    if (LocalSettingsQuery.current.isNotBlank()) return
    Text(
        words,
        style = Theme[typography][label].copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
        color = Theme[colors][text],
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 20.dp, bottom = 2.dp).semantics { heading() },
    )
}

/**
 * A switch row: its title level with the switch, one sentence of what it does, a [cost] on its own line, and More for
 * the rest. The whole row toggles; More only opens the words.
 */
@Composable
private fun Hf4Switch(title: String, short: String, more: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, cost: String? = null) {
    if (!settingRowShown(title, short, more)) return
    var open by remember(title) { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .lunaSettingTarget(title)
            .handCursor()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            LunaRowTitle(title, Theme[colors][text])
            Text(short, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            if (cost != null) Handsfree4Line(Lucide.Coins, cost, Theme[colors][text])
            if (open) Text(more, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(top = 2.dp))
            Text(
                stringResource(if (open) Res.string.luna_settings_less else Res.string.luna_settings_more),
                style = Theme[typography][label],
                color = Theme[colors][accentText],
                modifier = Modifier.handCursor().clickable(role = Role.Button) { open = !open }.padding(top = 2.dp, bottom = 2.dp, end = 12.dp),
            )
        }
        // Level with the title's line: a 28dp switch beside a 22dp line.
        Box(Modifier.offset(y = (-3).dp)) { Switch(checked) }
    }
}

/** Settings that belong to the switch above: set in, with a rule down their left. */
@Composable
private fun Hf4Nested(content: @Composable () -> Unit) {
    // A soft well with the accent's rule down its left: plainly part of the switch above.
    val rule = Theme[colors][accent].fade(0.6f)
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
            .clip(shape)
            .background(Theme[colors][surface3].fade(0.7f))
            .drawBehind { drawRect(rule, topLeft = Offset(0f, 0f), size = Size(3.dp.toPx(), size.height)) }
            .padding(start = 3.dp),
    ) { content() }
}

/** An icon and a line beside it. */
@Composable
private fun Handsfree4Line(icon: ImageVector, words: String, color: Color, iconColor: Color = color) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
        UnstyledIcon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.padding(top = 2.dp).size(14.dp))
        Text(words, style = Theme[typography][bodySmall], color = color, modifier = Modifier.weight(1f))
    }
}

/** What a row still needs, with an amber warning icon when the option is on. */
@Composable
private fun Handsfree4Need(note: String, warn: Boolean) {
    Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) {
        Handsfree4Line(
            if (warn) Lucide.TriangleAlert else Lucide.Info,
            note,
            Theme[colors][if (warn) text else textSecondary],
            Theme[colors][if (warn) warning else textSecondary],
        )
    }
}

@Composable
private fun Handsfree4Note(note: String) = Handsfree4Need(note, warn = true)
