package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Undo2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** Tidy up, or Undo tidy, under the composer after a dictation ([DictationTidy]). */
@Composable
internal fun TidyChip(tidy: DictationTidy?, composer: TextFieldState, onTidy: () -> Unit) {
    tidy ?: return
    val state = tidy.state.collectAsState().value
    if (!state.shown) return
    // Typing over the dictated draft withdraws the offer.
    LaunchedEffect(tidy, composer) { snapshotFlow { composer.text.toString() }.collect(tidy::composerChanged) }
    Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.before != null) {
            Button(stringResource(Res.string.listen_tidy_undo), onClick = tidy::undo, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Undo2)
        } else {
            Button(
                stringResource(if (state.working) Res.string.listen_tidy_working else Res.string.listen_tidy),
                onClick = onTidy,
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
                leadingIcon = Lucide.Sparkles,
                loading = state.working,
            )
        }
        if (state.failed) Text(stringResource(Res.string.listen_tidy_failed), style = Theme[typography][caption], color = Theme[colors][danger])
    }
}
