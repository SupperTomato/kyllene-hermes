package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.ChatsCostSource
import dev.hermeskotlin.core.magpie.ChatsMatch
import dev.hermeskotlin.core.magpie.chatsModelName
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.display
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.heading as headingStyle
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The chat's usage sheet's "Through Magpie" part: what the open chat cost through Magpie (billed by Magpie, or an
 * estimate when no Magpie request carries it), its requests and failures, its tokens, and the models that actually
 * answered. Drawn in the sheet's own look, from the Magpie page plugin's entry for the chat ([match]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MagpieChatsUsageSection(match: ChatsMatch, modifier: Modifier = Modifier) {
    val chat = match.chat
    val cost = chat.cost
    val kind = chat.kind
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(Res.string.magpie_chats_sheet_title),
                style = Theme[typography][headingStyle],
                color = Theme[colors][text],
                modifier = Modifier.padding(end = 12.dp).semantics { heading() },
            )
            MagpiePill(
                stringResource(
                    when (kind) {
                        ChatsCostSource.Magpie -> Res.string.magpie_chats_sheet_billed
                        ChatsCostSource.Hermes -> Res.string.magpie_chats_sheet_estimated
                        ChatsCostSource.Price -> Res.string.magpie_chats_sheet_priced
                        ChatsCostSource.None -> Res.string.magpie_chats_sheet_unpriced
                    },
                ),
                tone = if (kind == ChatsCostSource.Magpie) MagpieTone.Good else MagpieTone.Neutral,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val amount = cost?.let { (if (chat.estimate) "≈ " else "") + magpieUsd(it) } ?: stringResource(Res.string.magpie_chats_sheet_unpriced)
                val spoken = stringResource(Res.string.magpie_chats_sheet_cost_spoken, amount)
                val top = if (cost == null) 22.sp else 30.sp
                BasicText(
                    amount,
                    style = Theme[typography][display].copy(
                        fontSize = top,
                        lineHeight = 1.05.em,
                        fontWeight = FontWeight.SemiBold,
                        color = if (cost == null || chat.estimate) Theme[colors][textSecondary] else Theme[colors][text],
                    ),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = top),
                    modifier = Modifier.semantics { contentDescription = spoken },
                )
                Text(
                    stringResource(chatsCostSourceText(kind)),
                    style = Theme[typography][bodySmall].copy(fontSize = 12.5.sp),
                    color = Theme[colors][textTertiary],
                )
            }
            ChatsUsageBadge(
                value = magpieCount(chat.requests),
                label = stringResource(if (chat.matched) Res.string.magpie_chats_sheet_requests else Res.string.magpie_chats_sheet_calls),
                failed = chat.errors?.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_chats_stat_failed, magpieCount(it)) },
            )
        }
        if (!match.exact) {
            Text(stringResource(Res.string.magpie_chats_sheet_continues), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        val parts = chatsTokenParts(chat.tokens)
        if (chat.tokens.total > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MagpieShareBar(parts.map { it.toDouble() }, ChatsTokenColors, height = 8.dp)
                MagpieChatsTokenLegend(parts)
            }
        }
        val models = chat.models.filter { it.name.isNotBlank() }
        if (models.isNotEmpty()) {
            val shape = RoundedCornerShape(Theme[radii][radiusMedium])
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Theme[colors][surface2])
                    .border(1.dp, Theme[colors][stroke], shape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                val title = stringResource(if (chat.matched) Res.string.magpie_chats_detail_models else Res.string.magpie_chats_sheet_model_hermes)
                Text(
                    title,
                    style = Theme[typography][dev.hermeskotlin.designsystem.label],
                    color = Theme[colors][textTertiary],
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp).semantics {
                        heading()
                        contentDescription = title
                    },
                )
                models.forEachIndexed { index, model ->
                    if (index > 0) MagpieDivider()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 36.dp).semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.size(8.dp).background(chatsSeriesColor(index), RoundedCornerShape(2.dp)))
                        Text(
                            chatsModelName(model.name),
                            style = Theme[typography][bodySmall].copy(fontSize = 13.sp),
                            color = Theme[colors][text],
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (model.requests > 0) {
                            Text(
                                stringResource(Res.string.magpie_chats_requests_short, magpieCount(model.requests)),
                                style = Theme[typography][code].copy(fontSize = 12.sp),
                                color = Theme[colors][textTertiary],
                                maxLines = 1,
                                textAlign = TextAlign.End,
                                modifier = Modifier.widthIn(min = 64.dp),
                            )
                        }
                        Text(
                            model.cost?.let(::magpieUsd) ?: "—",
                            style = Theme[typography][code].copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = Theme[colors][text],
                            maxLines = 1,
                            textAlign = TextAlign.End,
                            modifier = Modifier.widthIn(min = 64.dp),
                        )
                    }
                }
            }
        }
    }
}

/** A count over what it counts on a small bordered tile, with failures under it. */
@Composable
private fun ChatsUsageBadge(value: String, label: String, failed: String?) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier
            .widthIn(min = 84.dp, max = 150.dp)
            .clip(shape)
            .background(Theme[colors][surface2])
            .border(1.dp, Theme[colors][stroke], shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clearAndSetSemantics { contentDescription = listOfNotNull("$value $label", failed).joinToString(", ") },
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(value, style = Theme[typography][code].copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        Text(label, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], textAlign = TextAlign.End)
        if (failed != null) Text(failed, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][danger], textAlign = TextAlign.End)
    }
}
