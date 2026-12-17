package dev.hermeskotlin.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.compactCount
import dev.hermeskotlin.core.insights.UsageReport
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.AppMark
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.chat.usd
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The usage card's figures: whose, which days, cost, tokens, chats, model calls and tool calls. */
data class UsagePosterData(
    val who: String,
    val range: String,
    val cost: Double,
    val tokens: Long,
    val chats: Int,
    val calls: Int,
    val toolCalls: Long,
)

fun UsageReport.posterData(who: String, range: String) = UsagePosterData(
    who = who,
    range = range,
    cost = totals.cost,
    tokens = totals.input + totals.output,
    chats = totals.sessions,
    calls = totals.apiCalls,
    toolCalls = tools.sumOf { it.count.toLong() },
)

/** A card of a period's usage to keep or share as a picture. */
@Composable
internal fun UsagePosterCard(data: UsagePosterData, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.width(320.dp).background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AppMark(28.dp, glow = false)
            Column {
                Text(data.who, style = Theme[typography][label], color = Theme[colors][text])
                Text(data.range, style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
        Text(usd(data.cost), style = Theme[typography][display].copy(fontSize = 34.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PosterFigure(compactCount(data.tokens), stringResource(Res.string.models_usage_poster_tokens))
            PosterFigure(compactCount(data.chats.toLong()), pluralStringResource(Res.plurals.sessions_insights_chats, data.chats))
            PosterFigure(compactCount(data.calls.toLong()), stringResource(Res.string.models_usage_poster_calls))
            PosterFigure(compactCount(data.toolCalls), stringResource(Res.string.models_usage_poster_tools))
        }
        Text(stringResource(Res.string.models_usage_poster_footer), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

@Composable
private fun PosterFigure(value: String, label: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(value, style = Theme[typography][title].copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        Text(label, style = Theme[typography][caption].copy(fontSize = 11.sp), color = Theme[colors][textTertiary])
    }
}

/** The card in a dialog, with Save and Share: the card drawn is the picture saved. */
@Composable
internal fun UsagePosterDialog(data: UsagePosterData?, onDismiss: () -> Unit) {
    if (data == null) return
    val layer = rememberGraphicsLayer()
    val actions = rememberMediaActions()
    val scope = rememberCoroutineScope()
    val name = "hermes-usage-${data.range.filter { it.isLetterOrDigit() || it == '-' }.take(40)}.png"
    suspend fun png(): ByteArray? = runCatching { usagePosterPng(layer.toImageBitmap()) }.getOrNull()
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.models_usage_share_card),
        actions = {
            Button(stringResource(Res.string.models_usage_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.models_usage_save), onClick = { scope.launch { png()?.let { actions.save(it, name) } } }, variant = ButtonVariant.Secondary)
            Button(stringResource(Res.string.models_usage_share), onClick = { scope.launch { png()?.let { actions.share(it, name) } } })
        },
    ) {
        UsagePosterCard(data, Modifier.recordInto(layer))
    }
}

private fun Modifier.recordInto(layer: GraphicsLayer): Modifier = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

/** [image] as PNG bytes; null when it can't be encoded. */
internal expect fun usagePosterPng(image: ImageBitmap): ByteArray?
