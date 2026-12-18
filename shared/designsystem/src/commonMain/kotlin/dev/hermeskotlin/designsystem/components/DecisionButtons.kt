package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** The touch target each answer of a [DecisionButtons] keeps, on the phone and under a mouse alike. */
val DecisionButtonHeight = 48.dp

private val DecisionGap = 12.dp
private val DecisionSize = ButtonSize.Small

/** Narrower than this, a half is too small for a thumb and the answers stack. */
private val DecisionMinHalf = 104.dp

/**
 * Two answers to one question that must weigh the same: the same [ButtonVariant.Tonal] pill, the same width (half the
 * row each), [DecisionButtonHeight] tall and 12 apart, the safe answer first. For confirmations where a glowing "yes"
 * beside a quiet "no" would nudge toward the riskier one: an approval, a code comparison, a request with effects.
 * The icons go first when the row is narrow; past that a label wraps inside its pill, and only a row too narrow for
 * two thumbs stacks them (safe on top). Each answer is switched off on its own ([safeEnabled], [confirmEnabled]);
 * [confirming] shows a spinner on the confirm and holds it while it goes.
 */
@Composable
fun DecisionButtons(
    safe: String,
    onSafe: () -> Unit,
    confirm: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    safeIcon: ImageVector? = null,
    confirmIcon: ImageVector? = null,
    safeEnabled: Boolean = true,
    confirmEnabled: Boolean = true,
    confirming: Boolean = false,
) {
    val withIcons = maxOf(DecisionSize.labelledIconWidth(safe), DecisionSize.labelledIconWidth(confirm))
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val half = (maxWidth - DecisionGap) / 2
        val icons = withIcons <= half
        val stacked = half < DecisionMinHalf
        val safeButton = @Composable { m: Modifier ->
            Button(
                safe,
                onClick = onSafe,
                variant = ButtonVariant.Tonal,
                size = DecisionSize,
                leadingIcon = safeIcon?.takeIf { icons || (stacked && withIcons <= maxWidth) },
                enabled = safeEnabled,
                modifier = m.heightIn(min = DecisionButtonHeight),
            )
        }
        val confirmButton = @Composable { m: Modifier ->
            Button(
                confirm,
                onClick = onConfirm,
                variant = ButtonVariant.Tonal,
                size = DecisionSize,
                leadingIcon = confirmIcon?.takeIf { icons || (stacked && withIcons <= maxWidth) },
                enabled = confirmEnabled && !confirming,
                loading = confirming,
                modifier = m.heightIn(min = DecisionButtonHeight),
            )
        }
        if (stacked) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DecisionGap)) {
                safeButton(Modifier.fillMaxWidth())
                confirmButton(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DecisionGap), verticalAlignment = Alignment.CenterVertically) {
                safeButton(Modifier.weight(1f))
                confirmButton(Modifier.weight(1f))
            }
        }
    }
}
