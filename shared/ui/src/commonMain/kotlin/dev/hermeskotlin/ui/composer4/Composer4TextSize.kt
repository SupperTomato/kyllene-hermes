package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Plus
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.composer3.displayFor
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.composer3.LocalComposer3Chat
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Text size per chat (composer4, R4-1-24): a chat can have its own text size on top of the app's (Settings › Text size),
 * kept with the chat's other display choices on this device (Composer3ChatDisplay.textScale) and reset in one tap. It
 * sizes the chat's messages; the bars and the composer keep the app's size. Redde's per-conversation text size
 * (goosehouse-llc/redde, FSL-1.1-MIT) gave the idea; written afresh.
 */

/** The sizes a chat can take, times the app's. 100% is no size of its own. */
val COMPOSER4_TEXT_SCALES: List<Float> = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.75f)

/**
 * The next size up or down from [current] (null: the app's, 100%), or null where that lands on 100%, so the chat
 * follows the app again. A stored size between steps moves to the nearest step that way; at either end it stays.
 */
fun composer4StepTextScale(current: Float?, up: Boolean): Float? {
    val now = current ?: 1f
    val next = if (up) {
        COMPOSER4_TEXT_SCALES.firstOrNull { it > now + 0.001f } ?: COMPOSER4_TEXT_SCALES.last()
    } else {
        COMPOSER4_TEXT_SCALES.lastOrNull { it < now - 0.001f } ?: COMPOSER4_TEXT_SCALES.first()
    }
    return next.takeUnless { abs(it - 1f) < 0.001f }
}

/** A stored size made safe to draw: a garbled value from an old or edited backup can't blow the text up. */
fun composer4SafeTextScale(scale: Float?): Float? =
    scale?.takeIf { it.isFinite() }?.coerceIn(COMPOSER4_TEXT_SCALES.first(), COMPOSER4_TEXT_SCALES.last())?.takeUnless { abs(it - 1f) < 0.001f }

/** [scale] as the row shows it: 115%. */
fun composer4TextScaleLabel(scale: Float?): String = "${((scale ?: 1f) * 100).roundToInt()}%"

/** The chat's messages drawn at its own text size, where it has one; nothing to provide otherwise. */
@Composable
fun composer4TextSizeLocals(): Array<ProvidedValue<*>> {
    val chat = LocalComposer3Chat.current ?: return emptyArray()
    val scale = composer4SafeTextScale(LocalAppSettings.current.composer3.displayFor(chat.key).textScale) ?: return emptyArray()
    val density = LocalDensity.current
    val scaled = remember(density, scale) { Density(density.density, density.fontScale * scale) }
    return arrayOf(LocalDensity provides scaled)
}

/** The Chat display sheet's Text size row: smaller, the size, larger, and Reset back to the app's size. */
@Composable
fun Composer4TextSizeRow(scale: Float?, onChange: (Float?) -> Unit) {
    val shown = composer4SafeTextScale(scale)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            stringResource(Res.string.composer4_text_size),
            style = Theme[typography][body].copy(fontWeight = FontWeight.Medium),
            color = Theme[colors][text],
        )
        Text(
            stringResource(Res.string.composer4_text_size_detail),
            style = Theme[typography][caption],
            color = Theme[colors][textSecondary],
        )
        // The stepper on the text's left edge (its buttons' press circles drawn as tonal discs), Reset on the right.
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                Lucide.Minus,
                stringResource(Res.string.composer4_text_smaller),
                onClick = { onChange(composer4StepTextScale(shown, up = false)) },
                enabled = (shown ?: 1f) > COMPOSER4_TEXT_SCALES.first() + 0.001f,
                tint = Theme[colors][text],
                containerColor = Theme[colors][surface3],
                modifier = Modifier.offset(x = (-3).dp),
            )
            Text(
                composer4TextScaleLabel(shown),
                style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                // Gold once the chat has a size of its own, as Reset then can act.
                color = Theme[colors][if (shown == null) textSecondary else accentText],
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 56.dp),
            )
            IconButton(
                Lucide.Plus,
                stringResource(Res.string.composer4_text_larger),
                onClick = { onChange(composer4StepTextScale(shown, up = true)) },
                enabled = (shown ?: 1f) < COMPOSER4_TEXT_SCALES.last() - 0.001f,
                tint = Theme[colors][text],
                containerColor = Theme[colors][surface3],
            )
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                Button(
                    stringResource(Res.string.composer4_text_reset),
                    onClick = { onChange(null) },
                    variant = ButtonVariant.Outline,
                    size = ButtonSize.Small,
                    enabled = shown != null,
                    // As tall as the stepper's discs beside it.
                    modifier = Modifier.heightIn(min = 42.dp),
                )
            }
        }
    }
}
