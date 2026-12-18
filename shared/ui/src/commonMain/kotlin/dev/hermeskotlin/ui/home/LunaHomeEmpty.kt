package dev.hermeskotlin.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.MoonOrb
import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.components.TintedIconSize
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** What Home's list has nothing of. */
enum class LunaHomeEmptyKind { FirstRun, NoUnread, NoPinned, Offline }

/**
 * Home's empty list, drawn in the list's place under the greeting: a first run (the moon, a hello and a way to start),
 * nothing unread or pinned under those filters, or a gateway Luna can't reach ([detail] says why) with nothing saved.
 * [onAction] is the one action: start a chat, or try again.
 */
@Composable
fun LunaHomeEmpty(kind: LunaHomeEmptyKind, modifier: Modifier = Modifier, detail: String? = null, onAction: (() -> Unit)? = null) {
    val (head, body) = when (kind) {
        LunaHomeEmptyKind.FirstRun -> Res.string.luna_shell_first_title to Res.string.luna_shell_first_body
        LunaHomeEmptyKind.NoUnread -> Res.string.luna_shell_none_unread_title to Res.string.luna_shell_none_unread_body
        LunaHomeEmptyKind.NoPinned -> Res.string.luna_shell_none_pinned_title to Res.string.luna_shell_none_pinned_body
        LunaHomeEmptyKind.Offline -> Res.string.luna_shell_offline_title to Res.string.luna_shell_offline_body
    }
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (kind) {
            LunaHomeEmptyKind.FirstRun -> MoonOrb(64.dp, modifier = Modifier.padding(16.dp))
            LunaHomeEmptyKind.NoUnread -> TintedIcon(Lucide.MessageCircle, Theme[colors][tintPeriwinkle], size = TintedIconSize.Tile, glow = true)
            LunaHomeEmptyKind.NoPinned -> TintedIcon(Lucide.Pin, Theme[colors][tintAmber], size = TintedIconSize.Tile, glow = true)
            LunaHomeEmptyKind.Offline -> TintedIcon(Lucide.CloudOff, Theme[colors][tintSilver], size = TintedIconSize.Tile, glow = true)
        }
        Text(
            stringResource(head),
            style = Theme[typography][heading],
            color = Theme[colors][text],
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp).semantics { heading() },
        )
        Text(
            listOfNotNull(stringResource(body), detail?.takeIf { it.isNotBlank() }).joinToString("\n"),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        if (onAction != null) {
            when (kind) {
                LunaHomeEmptyKind.FirstRun -> Button(stringResource(Res.string.luna_shell_first_action), onClick = onAction, modifier = Modifier.padding(top = 8.dp))
                LunaHomeEmptyKind.Offline -> Button(
                    stringResource(Res.string.luna_shell_try_again), onClick = onAction, variant = ButtonVariant.Secondary,
                    leadingIcon = Lucide.RefreshCw, modifier = Modifier.padding(top = 8.dp),
                )
                else -> Unit
            }
        }
    }
}
