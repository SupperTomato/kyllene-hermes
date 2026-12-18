package dev.hermeskotlin.ui.chatextras4

import com.composables.icons.lucide.CircleCheck
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowDownToLine
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.X
import androidx.compose.ui.graphics.vector.ImageVector
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.SessionRefusal
import dev.hermeskotlin.core.chat.surfaceName
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.ChatActions
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Under the "open on another device" note: Pull it here, after a confirmation, when the gateway can
 * (`session.takeover`); otherwise why it can't. Draws nothing while the chat isn't refused.
 */
@Composable
fun ChatExtras4PullOffer(state: ChatState, actions: ChatActions) {
    val extras = actions.chatextras4 ?: return
    // After a confirmed /restart: the gateway going down and coming back (CommandViews.kt).
    val restart by extras.restart.collectAsStateWithLifecycle()
    restart?.let { watch ->
        NoteRow(
            stringResource(if (watch.back) Res.string.cx4_cmd_back else Res.string.cx4_cmd_restarting),
            if (watch.back) Lucide.CircleCheck else Lucide.RotateCw, onDismiss = extras::dismissRestart,
            tint = if (watch.back) Theme[colors][success] else null,
        )
    }
    val refused = state.refused
    LaunchedEffect(refused) { extras.checkPull(refused) }
    val pull by extras.pull.collectAsStateWithLifecycle()
    if (refused != SessionRefusal.OpenElsewhere && pull !is PullState.Pulled && pull !is PullState.Pulling) return
    var confirm by remember { mutableStateOf(false) }
    PullOfferView(pull, onPull = { confirm = true }, onDismiss = extras::dismissPull)
    if (confirm) {
        val from = (pull as? PullState.Offer)?.from
        Dialog(
            visible = true,
            onDismissRequest = { confirm = false },
            title = stringResource(Res.string.cx4_pull_confirm_title),
            message = stringResource(Res.string.cx4_pull_confirm_body, surfaceName(from) ?: stringResource(Res.string.cx4_pull_other_device)),
            actions = {
                Button(stringResource(Res.string.common_cancel), onClick = { confirm = false }, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.cx4_pull_action), onClick = {
                    confirm = false
                    extras.pullHere()
                })
            },
        )
    }
}

/** The note itself, from [pull]: pure, so it can be drawn on its own. */
@Composable
internal fun PullOfferView(pull: PullState, onPull: () -> Unit, onDismiss: () -> Unit) {
    val other = stringResource(Res.string.cx4_pull_other_device)
    fun where(from: String?) = surfaceName(from) ?: other
    val (text, action) = when (pull) {
        PullState.Idle, PullState.Checking -> return
        is PullState.Offer -> stringResource(Res.string.cx4_pull_offer, where(pull.from)) to stringResource(Res.string.cx4_pull_action)
        is PullState.Busy -> stringResource(Res.string.cx4_pull_busy, where(pull.from)) to null
        PullState.Pulling -> stringResource(Res.string.cx4_pull_pulling) to null
        is PullState.Pulled -> stringResource(Res.string.cx4_pull_done, where(pull.from)) to null
        PullState.Raced -> stringResource(Res.string.cx4_pull_raced) to stringResource(Res.string.cx4_pull_action)
        PullState.AtCapacity -> stringResource(Res.string.cx4_pull_capacity) to null
        is PullState.Elsewhere -> stringResource(Res.string.cx4_pull_elsewhere, where(pull.from)) to null
        PullState.Unsupported -> stringResource(Res.string.cx4_pull_unsupported) to null
        is PullState.Failed -> (pull.message ?: stringResource(Res.string.cx4_pull_failed)) to stringResource(Res.string.cx4_pull_action)
    }
    Surface(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()) {
        Row(Modifier.padding(start = CX4_CARD_START, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 10.dp)) { Cx4CardIcon(Lucide.ArrowDownToLine, Theme[colors][accentText]) }
            // The action goes under the words, so a long sentence keeps the note's width (chatextras4 snapshots).
            androidx.compose.foundation.layout.Column(Modifier.weight(1f).padding(start = CX4_ICON_GAP, end = 6.dp, top = 10.dp, bottom = 8.dp)) {
                Text(text, style = Theme[typography][bodySmall], color = Theme[colors][dev.hermeskotlin.designsystem.text])
                if (action != null) {
                    // A real button, as Continue is: tonal, under the words.
                    Button(action, onClick = onPull, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.ArrowDownToLine, modifier = Modifier.padding(top = 8.dp))
                }
            }
            if (pull !is PullState.Pulling) IconButton(Lucide.X, contentDescription = stringResource(Res.string.chat_dismiss), onClick = onDismiss)
        }
    }
}

/** A one-line note with an icon and a close button, as the pull offer looks. */
@Composable
internal fun NoteRow(text: String, icon: ImageVector, tint: androidx.compose.ui.graphics.Color? = null, onDismiss: () -> Unit) {
    Surface(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()) {
        Row(Modifier.padding(start = CX4_CARD_START, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            UnstyledIcon(icon, contentDescription = null, tint = tint ?: Theme[colors][accentText], modifier = Modifier.size(16.dp))
            Box(Modifier.weight(1f).padding(start = CX4_ICON_GAP, end = 6.dp)) {
                Text(text, style = Theme[typography][bodySmall], color = Theme[colors][dev.hermeskotlin.designsystem.text])
            }
            IconButton(Lucide.X, contentDescription = stringResource(Res.string.chat_dismiss), onClick = onDismiss)
        }
    }
}
