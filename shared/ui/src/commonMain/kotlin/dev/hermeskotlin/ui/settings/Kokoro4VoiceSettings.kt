package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.VoiceOutput3Services
import dev.hermeskotlin.core.voice.engines.KokoroPack
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.core.voice.engines.SpeechModelProblem
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.formatBytes
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * Settings › Voice › Voice replies with (round 4, kokoro4): the voices as a list, each with a line saying what it is,
 * and under This phone a card that says whether Kokoro is here, with a one-tap download (its size on the button) while
 * it isn't. Kokoro on this phone is what Android's full build voices replies with (Kokoro4PhoneVoice.kt).
 */

/** One choice under Voice replies with: the source, its name and a one-line caption. */
internal data class Kokoro4VoiceOption(val source: SpeechOutputSource, val label: String, val caption: String)

/** The choices offered, in the order shown: This phone first where Kokoro can be had, since it's the default there. */
@Composable
internal fun kokoro4VoiceOptions(sources: List<SpeechOutputSource>): List<Kokoro4VoiceOption> {
    val ordered = sources.sortedBy { if (it == SpeechOutputSource.OnPhone) -1 else it.ordinal }
    return ordered.map { source ->
        val (label, caption) = when (source) {
            SpeechOutputSource.OnPhone -> Res.string.kokoro4_label_phone to Res.string.kokoro4_choice_phone
            SpeechOutputSource.Hermes -> Res.string.kokoro4_label_hermes to Res.string.kokoro4_choice_hermes
            SpeechOutputSource.Wyoming -> Res.string.kokoro4_label_wyoming to Res.string.kokoro4_choice_wyoming
            SpeechOutputSource.SpeechServer -> Res.string.kokoro4_label_server to Res.string.kokoro4_choice_server
        }
        Kokoro4VoiceOption(source, stringResource(label), stringResource(caption))
    }
}

/**
 * The list of voices: a title, one row per voice with a radio mark, its name and a line about it, and the picked
 * voice's longer note ([detail]) under them, if any.
 */
@Composable
internal fun Kokoro4VoiceChoice(
    title: String,
    detail: String?,
    /** What uses the voice, under the title. */
    caption: String? = null,
    options: List<Kokoro4VoiceOption>,
    selected: SpeechOutputSource,
    onSelect: (SpeechOutputSource) -> Unit,
    /** Drawn right under the picked voice's row, on the radios' left edge (This phone: Kokoro's card). */
    under: @Composable (SpeechOutputSource) -> Unit = {},
) {
    if (!settingRowShown(title, detail, *options.flatMap { listOf(it.label, it.caption) }.toTypedArray())) return
    Column(Modifier.fillMaxWidth().lunaSettingTarget(title).padding(top = 14.dp, bottom = if (detail == null) 6.dp else 14.dp)) {
        Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // The group's heading outweighs its options' names.
            Text(title, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
            if (caption != null) LunaCaption(caption)
        }
        // More room between the voices than between a voice's name and its line.
        Column(Modifier.fillMaxWidth().padding(top = 8.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val shape = RoundedCornerShape(Theme[radii][radiusMedium])
            for (option in options) {
                val picked = option.source == selected
                // The picked voice and what goes with it (Kokoro's card) on one soft accent block, inset so its edge
                // clears the card's.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .then(if (picked) Modifier.background(Theme[colors][accentSoft], shape).border(1.dp, Theme[colors][accentStroke], shape) else Modifier),
                ) {
                    Kokoro4VoiceOptionRow(option, picked) { onSelect(option.source) }
                    if (picked) under(option.source)
                }
            }
        }
        if (detail != null) LunaCaption(detail, modifier = Modifier.padding(horizontal = 14.dp).padding(top = 4.dp))
    }
}

@Composable
private fun Kokoro4VoiceOptionRow(option: Kokoro4VoiceOption, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .handCursor()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(KOKORO4_LEAD, 22.dp), contentAlignment = Alignment.Center) { Kokoro4Radio(selected) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                option.label,
                style = if (selected) Theme[typography][body].copy(fontWeight = FontWeight.SemiBold) else Theme[typography][body],
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                option.caption,
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A radio mark in the theme's own colours: an accent ring with a dot when picked, a quiet ring otherwise. */
@Composable
private fun Kokoro4Radio(selected: Boolean) {
    val ring = if (selected) Theme[colors][accentText] else Theme[colors][textSecondary]
    Box(Modifier.size(20.dp).border(2.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(10.dp).background(Theme[colors][accentText], CircleShape))
    }
}

/** How wide the lead of a row is (the radio's slot, the card's icon), so all their words start at one edge. */
private val KOKORO4_LEAD = 38.dp

/** Kokoro can be had on this device (Android's `full` flavour): Settings offers This phone as the voice of replies. */
internal fun engines4PhoneVoiceOffered(): Boolean = !dev.hermeskotlin.ui.isDesktop && runCatching { VoiceOutput3Services.kokoro() }.getOrNull() != null

/** Where Kokoro is, as This phone's card draws it. */
internal sealed interface Kokoro4Pack {
    data object Ready : Kokoro4Pack
    data object Missing : Kokoro4Pack
    data class Downloading(val done: Long, val total: Long) : Kokoro4Pack
    data class Failed(val problem: SpeechModelProblem) : Kokoro4Pack
    data object Unsupported : Kokoro4Pack
}

/** [state] of a Kokoro that can ([unsupported] false) or can't run here, as the card draws it. */
internal fun kokoro4Pack(state: KokoroState, unsupported: Boolean): Kokoro4Pack = when {
    unsupported -> Kokoro4Pack.Unsupported
    else -> when (state) {
        KokoroState.Installed -> Kokoro4Pack.Ready
        KokoroState.NotInstalled -> Kokoro4Pack.Missing
        is KokoroState.Downloading -> Kokoro4Pack.Downloading(state.done, state.total)
        is KokoroState.Failed -> Kokoro4Pack.Failed(state.problem)
    }
}

/** Under This phone: whether Kokoro is here, its download while it isn't. Nothing where there's no Kokoro (tests). */
@Composable
internal fun Engines4PhoneVoiceRow() {
    val kokoro = remember { runCatching { VoiceOutput3Services.kokoro() }.getOrNull() } ?: return
    val state by kokoro.state.collectAsState()
    val unsupported = remember(kokoro) { kokoro.unsupported() != null }
    val metered = remember(state) { runCatching { kokoro.metered() }.getOrDefault(false) }
    Engines4PhoneVoiceView(kokoro4Pack(state, unsupported), metered = metered, onDownload = kokoro::download, onStop = kokoro::cancel)
}

/**
 * This phone's card as drawn, a tonal block under its row: a round icon, what Kokoro's state means for replies, and the
 * one button it needs at one width in every state (Download with its size, Stop while it comes, Download again).
 */
@Composable
internal fun Engines4PhoneVoiceView(pack: Kokoro4Pack, metered: Boolean = false, onDownload: () -> Unit = {}, onStop: () -> Unit = {}) {
    val size = formatBytes(KokoroPack.totalBytes)
    val (icon, tone) = when (pack) {
        Kokoro4Pack.Ready -> Lucide.CircleCheck to LunaTone.Mint
        Kokoro4Pack.Missing, is Kokoro4Pack.Downloading -> Lucide.Download to LunaTone.Accent
        is Kokoro4Pack.Failed -> Lucide.TriangleAlert to LunaTone.Rose
        Kokoro4Pack.Unsupported -> Lucide.Smartphone to LunaTone.Amber
    }
    val title = stringResource(
        when (pack) {
            Kokoro4Pack.Ready -> Res.string.kokoro4_ready_title
            Kokoro4Pack.Missing -> Res.string.kokoro4_missing_title
            is Kokoro4Pack.Downloading -> Res.string.kokoro4_downloading_title
            is Kokoro4Pack.Failed -> Res.string.kokoro4_failed_title
            Kokoro4Pack.Unsupported -> Res.string.kokoro4_unsupported_title
        },
    )
    val detail = when (pack) {
        Kokoro4Pack.Ready -> stringResource(Res.string.kokoro4_ready_detail)
        Kokoro4Pack.Missing -> stringResource(Res.string.kokoro4_missing_detail, size) +
            if (metered) " " + stringResource(Res.string.speng_download_metered) else ""
        is Kokoro4Pack.Downloading -> stringResource(Res.string.kokoro4_downloading_detail, formatBytes(pack.done), formatBytes(pack.total))
        is Kokoro4Pack.Failed -> stringResource(
            if (pack.problem == SpeechModelProblem.Network) Res.string.kokoro4_resume else kokoro4FailureText(pack.problem),
        ) + " " + stringResource(Res.string.kokoro4_meanwhile)
        Kokoro4Pack.Unsupported -> stringResource(Res.string.kokoro4_unsupported_detail)
    }
    val cardShape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .fillMaxWidth()
            // Inside the picked voice's block: its edge on the radios' left edge.
            .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
            .background(Theme[colors][surface2], cardShape)
            .border(1.dp, Theme[colors][stroke], cardShape)
            // 8dp in: its icon on the radios' left edge, its words on the voices' names.
            .padding(start = 8.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        LunaRoundIcon(icon, tone)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            if (pack is Kokoro4Pack.Downloading) Kokoro4Progress(pack.done, pack.total, Modifier.padding(top = 8.dp))
            when (pack) {
                Kokoro4Pack.Missing -> Button(
                    stringResource(Res.string.kokoro4_download, size),
                    onClick = onDownload,
                    variant = ButtonVariant.Primary,
                    size = ButtonSize.Medium,
                    leadingIcon = Lucide.Download,
                    modifier = Modifier.padding(top = 10.dp).fillMaxWidth(),
                )
                is Kokoro4Pack.Downloading -> Button(
                    stringResource(Res.string.speng_model_stop),
                    onClick = onStop,
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Medium,
                    modifier = Modifier.padding(top = 10.dp).fillMaxWidth(),
                )
                is Kokoro4Pack.Failed -> Button(
                    stringResource(Res.string.kokoro4_download_again, size),
                    onClick = onDownload,
                    variant = ButtonVariant.Primary,
                    size = ButtonSize.Medium,
                    leadingIcon = Lucide.Download,
                    modifier = Modifier.padding(top = 10.dp).fillMaxWidth(),
                )
                else -> Unit
            }
        }
    }
}

/** A thin bar of how much of [total] is [done], in the accent on the theme's quiet track. */
@Composable
internal fun Kokoro4Progress(done: Long, total: Long, modifier: Modifier = Modifier) {
    val fraction = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
    Box(modifier.fillMaxWidth().height(6.dp).background(Theme[colors][textTertiary].fade(0.7f), CircleShape)) {
        if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Theme[colors][accentText], CircleShape))
    }
}

/** What a failed download says. */
internal fun kokoro4FailureText(problem: SpeechModelProblem): StringResource = when (problem) {
    SpeechModelProblem.NoSpace -> Res.string.speng_model_failed_space
    SpeechModelProblem.Network -> Res.string.speng_model_failed_network
    SpeechModelProblem.Checksum -> Res.string.speng_model_failed_checksum
    SpeechModelProblem.Unsupported, SpeechModelProblem.Other -> Res.string.speng_model_failed_other
}
