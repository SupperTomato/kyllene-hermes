package dev.hermeskotlin.ui.chatextras4

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.FileCode
import com.composables.icons.lucide.FileJson
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Image as ImageIcon
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chatextras4.ChatReplay
import dev.hermeskotlin.core.chatextras4.ChatReplays
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.fade
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.skyBottom
import dev.hermeskotlin.designsystem.skyTop
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Share replay: the chat as a redacted HTML page, Markdown, JSON or a 1200x630 PNG card, made on this device and
 * written only where the user saves or shares it. Safe Share is on each time the sheet opens.
 */
@Composable
internal fun ReplaySheet(visible: Boolean, state: ChatState, title: String, sessionId: String?, onDismiss: () -> Unit) {
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        var safe by rememberSaveable(visible) { mutableStateOf(true) }
        val model = state.model
        val replay = remember(state.messages, title, safe, model) {
            runCatching { ChatReplays.build(title, sessionId, model, state.messages, safeShare = safe) }.getOrNull()
        }
        val media = rememberMediaActions()
        val scope = rememberCoroutineScope()
        val measurer = rememberTextMeasurer()
        val card = ReplayCardColors(
            top = Theme[colors][skyTop], bottom = Theme[colors][skyBottom], accent = Theme[colors][accentText],
            ink = Theme[colors][dev.hermeskotlin.designsystem.text], dim = Theme[colors][textSecondary],
        )
        val labels = ReplayCardWords(
            eyebrow = stringResource(Res.string.cx4_replay_card_eyebrow),
            counts = replay?.let { stringResource(Res.string.cx4_replay_card_counts, it.prompts, it.replies, it.toolCalls) }.orEmpty(),
            safe = stringResource(Res.string.cx4_replay_card_safe),
        )
        val image = remember(replay, card, labels) { replay?.let { runCatching { drawReplayCard(it, measurer, card, labels) }.getOrNull() } }
        var notice by remember { mutableStateOf<String?>(null) }
        fun export(bytes: ByteArray, name: String) {
            scope.launch {
                if (isDesktop) notice = media.saveOutcome(bytes, name)?.text else media.share(bytes, name)
            }
        }
        ReplaySheetView(
            safe = safe,
            onSafe = { safe = it },
            replay = replay,
            card = image,
            notice = notice,
            onHtml = { replay?.let { export(ChatReplays.html(it).encodeToByteArray(), ChatReplays.fileName(it, "html")) } },
            onMarkdown = { replay?.let { export(ChatReplays.markdown(it).encodeToByteArray(), ChatReplays.fileName(it, "md")) } },
            onJson = { replay?.let { export(ChatReplays.json(it).encodeToByteArray(), ChatReplays.fileName(it, "json")) } },
            onCard = {
                val r = replay ?: return@ReplaySheetView
                val png = image?.let { runCatching { dev.hermeskotlin.ui.files.filesEncodePng(it) }.getOrNull() } ?: return@ReplaySheetView
                export(png, ChatReplays.fileName(r, "png"))
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReplaySheetView(
    safe: Boolean,
    onSafe: (Boolean) -> Unit,
    replay: ChatReplay?,
    card: ImageBitmap?,
    notice: String?,
    onHtml: () -> Unit,
    onMarkdown: () -> Unit,
    onJson: () -> Unit,
    onCard: () -> Unit,
) {
    SheetHeader(stringResource(Res.string.cx4_replay_title), stringResource(Res.string.cx4_replay_subtitle))
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SwitchRow(stringResource(Res.string.cx4_replay_safe), stringResource(if (safe) Res.string.cx4_replay_safe_on else Res.string.cx4_replay_safe_off), safe, onSafe)
        if (card != null) {
            Image(card, contentDescription = stringResource(Res.string.cx4_replay_card_preview), modifier = Modifier.fillMaxWidth().aspectRatio(1200f / 630f).clip(RoundedCornerShape(14.dp)))
        }
        val found = replay?.redactions?.total ?: 0
        Text(
            if (!safe) stringResource(Res.string.cx4_replay_unsafe_warning)
            else if (found > 0) stringResource(Res.string.cx4_replay_redacted, found)
            else stringResource(Res.string.cx4_replay_nothing_found),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val enabled = replay != null && replay.events.isNotEmpty()
            Button(stringResource(Res.string.cx4_replay_html), onClick = onHtml, enabled = enabled, size = ButtonSize.Small, leadingIcon = Lucide.FileCode)
            Button(stringResource(Res.string.cx4_replay_markdown), onClick = onMarkdown, enabled = enabled, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.FileText)
            Button(stringResource(Res.string.cx4_replay_json), onClick = onJson, enabled = enabled, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.FileJson)
            Button(stringResource(Res.string.cx4_replay_card), onClick = onCard, enabled = enabled && card != null, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.ImageIcon)
        }
        if (notice != null) Text(notice, style = Theme[typography][caption], color = Theme[colors][textSecondary])
    }
}

internal data class ReplayCardColors(val top: Color, val bottom: Color, val accent: Color, val ink: Color, val dim: Color)
internal data class ReplayCardWords(val eyebrow: String, val counts: String, val safe: String)

/** The 1200x630 share card: the night sky, the chat's title, its counts and the Safe Share mark. */
internal fun drawReplayCard(replay: ChatReplay, measurer: TextMeasurer, colors: ReplayCardColors, words: ReplayCardWords): ImageBitmap {
    val width = 1200
    val height = 630
    val image = ImageBitmap(width, height)
    val cardDensity = Density(1f)
    CanvasDrawScope().draw(cardDensity, LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat())) {
        drawRect(Brush.verticalGradient(listOf(colors.top, colors.bottom)))
        // The moon: a disc with its lit edge in the accent, top right.
        drawCircle(colors.accent.fade(0.18f), radius = 150f, center = Offset(1030f, 150f))
        drawCircle(colors.accent, radius = 70f, center = Offset(1030f, 150f))
        drawCircle(colors.top, radius = 64f, center = Offset(1056f, 132f))
        val margin = 72f
        // Measured at the card's own scale (1 px = 1 unit), not the screen's, so the layout is the same on every device.
        fun line(text: String, style: TextStyle, maxLines: Int = 1) = measurer.measure(
            text, style, overflow = TextOverflow.Ellipsis, maxLines = maxLines, density = cardDensity,
            // Clear of the moon and its glow (from x = 880).
            constraints = Constraints(maxWidth = (880 - 40 - margin).toInt()),
        )
        drawText(line(words.eyebrow.uppercase(), TextStyle(color = colors.accent, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)), topLeft = Offset(margin, 72f))
        // Two lines at most: the counts and the Safe Share mark keep their own band at the bottom.
        drawText(line(replay.title, TextStyle(color = colors.ink, fontSize = 64.sp, fontWeight = FontWeight.SemiBold, lineHeight = 76.sp), maxLines = 2), topLeft = Offset(margin, 140f))
        drawText(line(words.counts, TextStyle(color = colors.dim, fontSize = 32.sp)), topLeft = Offset(margin, height - 160f))
        if (replay.safeShare) {
            drawText(line(words.safe, TextStyle(color = colors.accent, fontSize = 30.sp, fontWeight = FontWeight.Medium)), topLeft = Offset(margin, height - 108f))
        }
    }
    return image
}
