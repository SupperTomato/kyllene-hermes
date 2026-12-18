package dev.hermeskotlin.ui.apiserver

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Hourglass
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquarePen
import com.composables.icons.lucide.Wrench
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.LocalDesktopLayout
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.ui.clearOfWindowControls
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.composables.icons.lucide.MessagesSquare
import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.components.TintedIconSize
import dev.hermeskotlin.ui.connect.LunaOnbTint

/*
 * polish9: how the API server's pages look. The parts ApiServerViews.kt draws them with: the page's bar (which says
 * this runs on an API server, and where), the tool line over a reply, the message field, the rows of Chats, Jobs and
 * About, and the line over a list with its Refresh. Looks and words only: every control does what it did.
 */

/**
 * The page's bar: Back, the server's name and, quietly under it, that this is an API server and its address, so the
 * chat can't be taken for one on the usual gateway. [action]: the open tab's own action at the end (New chat).
 */
@Composable
internal fun ApiServerPageBar(title: String, address: String, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clearOfWindowControls().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Lucide.ArrowLeft, contentDescription = stringResource(Res.string.common_back), onClick = onBack, tint = Theme[colors][textSecondary])
        Column(Modifier.weight(1f).padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = Theme[typography][dev.hermeskotlin.designsystem.title],
                color = Theme[colors][textColor],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(Res.string.port4_polish9_api_where, address),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        action?.invoke()
    }
}

/** Start a new chat, labelled, in the bar: the same action the composer's unlabelled pen was. */
@Composable
internal fun ApiServerNewChatButton(enabled: Boolean, onClick: () -> Unit) {
    Button(
        text = stringResource(Res.string.port4_endpoints4_api_new_chat),
        onClick = onClick,
        enabled = enabled,
        variant = ButtonVariant.Ghost,
        size = ButtonSize.Small,
        leadingIcon = Lucide.SquarePen,
        accessibleLabel = stringResource(Res.string.port4_polish9_api_new_chat_spoken),
        modifier = Modifier.heightIn(min = MinTouchTarget),
    )
}

/**
 * The tools over a reply. [waiting]: the reply's last tool waits for the user's OK (the approval under the chat), so
 * it says so rather than "Ran".
 */
@Composable
internal fun ApiServerToolLine(tools: List<String>, waiting: Boolean) {
    val names = tools.distinct()
    val text = if (waiting) {
        val last = tools.last()
        val before = names.filter { it != last }
        val wait = stringResource(Res.string.port4_polish9_api_tool_waiting, last)
        if (before.isEmpty()) wait else stringResource(Res.string.port4_endpoints4_api_ran_tools, before.joinToString()) + " · " + wait
    } else {
        stringResource(Res.string.port4_endpoints4_api_ran_tools, names.joinToString())
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        UnstyledIcon(
            if (waiting) Lucide.Hourglass else Lucide.Wrench,
            contentDescription = null,
            tint = if (waiting) Theme[colors][warning] else Theme[colors][textSecondary],
            modifier = Modifier.size(14.dp),
        )
        Text(text, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The message field, its placeholder nearer the secondary text colour so it reads on the field, still short of typed text. */
@Composable
internal fun ApiServerMessageField(
    state: TextFieldState,
    placeholder: String,
    keyboardOptions: KeyboardOptions,
    onKeyboardAction: KeyboardActionHandler?,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        TextField(
            state = state,
            singleLine = false,
            maxLines = 5,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            modifier = Modifier.fillMaxWidth(),
        )
        // Over the field where its text starts (the field's own inset), and only while it's empty; taps go through.
        if (state.text.isEmpty()) {
            Text(
                placeholder,
                style = Theme[typography][body],
                color = Theme[colors][textSecondary].let { it.copy(alpha = it.alpha * 0.8f) },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = if (LocalDesktopLayout.current) 12.dp else 16.dp, end = 16.dp),
            )
        }
    }
}

/** A chat with nothing in it yet: what to do, and (quietly) that it runs on the API server, in the middle of the room. */
@Composable
internal fun ApiServerEmptyChat(modifier: Modifier = Modifier) {
    Column(
        modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TintedIcon(Lucide.MessagesSquare, LunaOnbTint.chat, size = TintedIconSize.Large)
        Text(
            stringResource(Res.string.port4_polish9_api_empty_title),
            style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
            color = Theme[colors][textColor],
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            stringResource(Res.string.port4_polish9_api_empty_detail),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            textAlign = TextAlign.Center,
        )
    }
}
