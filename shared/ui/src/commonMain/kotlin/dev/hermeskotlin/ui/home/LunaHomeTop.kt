package dev.hermeskotlin.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.SquarePen
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.LocalLunaSky
import dev.hermeskotlin.designsystem.components.MoonOrb
import dev.hermeskotlin.designsystem.components.MoonPhase
import dev.hermeskotlin.designsystem.components.MoonPhaseName
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** The part of the day Home greets by. */
enum class LunaGreeting(val words: StringResource) {
    Morning(Res.string.luna_shell_greeting_morning),
    Afternoon(Res.string.luna_shell_greeting_afternoon),
    Evening(Res.string.luna_shell_greeting_evening),
    Night(Res.string.luna_shell_greeting_night),
}

/** The greeting for a local [hour] (0..23): morning from 5, afternoon from 12, evening from 18, night from 23. */
fun lunaGreetingFor(hour: Int): LunaGreeting = when (hour) {
    in 5..11 -> LunaGreeting.Morning
    in 12..17 -> LunaGreeting.Afternoon
    in 18..22 -> LunaGreeting.Evening
    else -> LunaGreeting.Night
}

/** [words] with its `*…*` part marked for the gold, and the words as a screen reader says them (no stars). */
fun lunaGreetingParts(words: String): Triple<String, String, String> {
    val open = words.indexOf('*')
    val close = if (open >= 0) words.indexOf('*', open + 1) else -1
    if (open < 0 || close < 0) return Triple(words, "", "")
    return Triple(words.substring(0, open), words.substring(open + 1, close), words.substring(close + 1))
}

/** A moon phase's name in the app's language. */
fun MoonPhaseName.words(): StringResource = when (this) {
    MoonPhaseName.New -> Res.string.luna_shell_moon_new
    MoonPhaseName.WaxingCrescent -> Res.string.luna_shell_moon_waxing_crescent
    MoonPhaseName.FirstQuarter -> Res.string.luna_shell_moon_first_quarter
    MoonPhaseName.WaxingGibbous -> Res.string.luna_shell_moon_waxing_gibbous
    MoonPhaseName.Full -> Res.string.luna_shell_moon_full
    MoonPhaseName.WaningGibbous -> Res.string.luna_shell_moon_waning_gibbous
    MoonPhaseName.LastQuarter -> Res.string.luna_shell_moon_last_quarter
    MoonPhaseName.WaningCrescent -> Res.string.luna_shell_moon_waning_crescent
}

/** Whether the scheme in force is a night one (Luna's Night, any dark style). */
@Composable
internal fun lunaNight(): Boolean = Theme[colors][background].luminance() < 0.5f

/**
 * Home's top bar: the crescent and the wordmark, then search and a new chat (the mockup's `.bar`): 56dp tall, the
 * wordmark at 24dp from the edge.
 */
@Composable
fun LunaHomeBar(onSearch: (() -> Unit)?, onNewChat: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 22.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(dev.hermeskotlin.designsystem.lunaCrescent(lunaNight()), contentDescription = null, modifier = Modifier.size(30.dp))
        Spacer(Modifier.width(9.dp))
        Text(
            stringResource(Res.string.luna_shell_wordmark),
            style = Theme[typography][wordmark],
            color = Theme[colors][text],
            singleLine = true,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (onSearch != null) {
            IconButton(Lucide.Search, contentDescription = stringResource(Res.string.luna_shell_search_chats), onClick = onSearch)
        }
        IconButton(Lucide.SquarePen, contentDescription = stringResource(Res.string.luna_shell_new_chat), onClick = onNewChat)
    }
}

/**
 * Home's greeting (the mockup's `.greet`): tonight's moon on a small glass chip ([moon]; null while Follow the real
 * moon is off), the time of day's greeting in Sora display with its key word in gold, and what Hermes is doing
 * ([working] chats running, [waiting] waiting on the user) on a line with a gold dot.
 */
@Composable
fun LunaGreetingBlock(greeting: LunaGreeting, moon: MoonPhase?, working: Int, waiting: Int, modifier: Modifier = Modifier) {
    val (before, gold, after) = lunaGreetingParts(stringResource(greeting.words))
    val night = lunaNight()
    val goldStyle = if (night) {
        SpanStyle(brush = Brush.verticalGradient(listOf(Theme[colors][accentHigh], Theme[colors][accent])))
    } else {
        SpanStyle(color = Theme[colors][accentText])
    }
    val words: AnnotatedString = remember(before, gold, after, goldStyle) {
        buildAnnotatedString {
            append(before)
            withStyle(goldStyle) { append(gold) }
            append(after)
        }
    }
    Column(modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 14.dp)) {
        if (moon != null) LunaMoonChip(moon)
        Text(
            words,
            style = Theme[typography][display],
            color = Theme[colors][text],
            modifier = Modifier.padding(top = if (moon != null) 12.dp else 0.dp).semantics {
                heading()
                contentDescription = before + gold + after
            },
        )
        val status = when {
            waiting == 1 -> stringResource(Res.string.luna_shell_waiting_one)
            waiting > 1 -> stringResource(Res.string.luna_shell_waiting_many, waiting)
            working == 1 -> stringResource(Res.string.luna_shell_working_one)
            working > 1 -> stringResource(Res.string.luna_shell_working_many, working)
            else -> null
        }
        if (status != null) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).background(Theme[colors][if (waiting > 0) warning else accent], CircleShape))
                Text(status, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 2)
            }
        }
    }
}

/** Tonight's moon on a 28dp glass chip: the moon itself, then its phase's name and how much of it is lit. */
@Composable
fun LunaMoonChip(moon: MoonPhase, modifier: Modifier = Modifier) {
    val name = stringResource(moon.name.words())
    val lit = (moon.litFraction * 100).roundToInt()
    val spoken = stringResource(Res.string.luna_shell_moon_tonight, name, lit)
    Row(
        modifier
            .heightIn(min = 28.dp)
            .background(Theme[colors][surface], CircleShape)
            .border(1.dp, Theme[colors][stroke], CircleShape)
            .padding(start = 5.dp, end = 11.dp)
            .clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MoonOrb(18.dp, phase = moon)
        Text("$name · $lit%", style = Theme[typography][caption], color = Theme[colors][textSecondary], singleLine = true)
    }
}

/** Home's filters, left to right. Bots and Archived show those lists in the chats' place. */
enum class LunaHomeFilter(val words: StringResource) {
    All(Res.string.luna_shell_filter_all),
    Unread(Res.string.luna_shell_filter_unread),
    Pinned(Res.string.luna_shell_filter_pinned),
    Bots(Res.string.luna_shell_filter_bots),
    Archived(Res.string.luna_shell_filter_archived),
}

/**
 * Home's filter chips (the mockup's `.chips`, 34dp glass pills from 12dp): All, Unread with its count, Pinned, Bots,
 * Archived; then, while any chat needs the user or is running, Needs you and Working with their counts, which narrow
 * the list as the old sidebar's status pills did. The row scrolls sideways when it doesn't fit.
 */
@Composable
fun LunaHomeChips(
    selected: LunaHomeFilter,
    unread: Int,
    onSelect: (LunaHomeFilter) -> Unit,
    modifier: Modifier = Modifier,
    needsYou: Int = 0,
    needsYouOn: Boolean = false,
    onNeedsYou: (() -> Unit)? = null,
    working: Int = 0,
    workingOn: Boolean = false,
    onWorking: (() -> Unit)? = null,
) {
    val label = stringResource(Res.string.luna_shell_filters)
    val scroll = rememberScrollState()
    Row(
        modifier
            .fillMaxWidth()
            // The last chip fades into the edge while more lie beyond it (the mockup's mask).
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (scroll.canScrollForward) {
                    drawRect(Brush.horizontalGradient(0.72f to Color.Black, 0.98f to Color.Transparent), blendMode = BlendMode.DstIn)
                }
            }
            .horizontalScroll(scroll)
            .padding(horizontal = 12.dp)
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (filter in LunaHomeFilter.entries) {
            Chip(
                text = stringResource(filter.words),
                selected = filter == selected,
                onClick = { onSelect(filter) },
                count = unread.takeIf { filter == LunaHomeFilter.Unread && it > 0 },
            )
        }
        if (onNeedsYou != null && (needsYou > 0 || needsYouOn)) {
            Chip(stringResource(Res.string.luna_shell_filter_needs_you), selected = needsYouOn, onClick = onNeedsYou, count = needsYou.takeIf { it > 0 }, countColor = Theme[colors][warning])
        }
        if (onWorking != null && (working > 0 || workingOn)) {
            Chip(stringResource(Res.string.luna_shell_filter_working), selected = workingOn, onClick = onWorking, count = working.takeIf { it > 0 })
        }
    }
}
