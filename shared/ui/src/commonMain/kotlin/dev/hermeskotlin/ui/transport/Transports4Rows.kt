package dev.hermeskotlin.ui.transport

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.hermeskotlin.designsystem.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.Switch
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

// The ways-in cards' rows, all on the card's content edge (the shared settings rows carry their own insets).

/** A switch with its title and what it does, the whole row toggling it. */
@Composable
internal fun T4Switch(title: String, detail: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            if (detail != null) Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
        Switch(checked)
    }
}

/** A text field with its label above and its helper or error below, all on the card's edge. */
@Composable
internal fun T4Field(
    state: TextFieldState,
    label: String,
    placeholder: String? = null,
    helper: String? = null,
    error: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    password: Boolean = false,
    singleLine: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textSecondary])
        TextField(
            state = state,
            placeholder = placeholder,
            keyboardOptions = keyboardOptions,
            password = password,
            singleLine = singleLine,
            maxLines = maxLines,
        )
        when {
            error != null -> Text(error, style = Theme[typography][bodySmall], color = Theme[colors][danger])
            helper != null -> Text(helper, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
    }
}

/** A key's fingerprint on its own line under its label, grouped so it can be compared by eye. */
@Composable
internal fun T4Fingerprint(label: String, fingerprint: String) {
    // A little air above the label, then the fingerprint set in its own tinted block, so it reads as one thing to compare.
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textSecondary])
        // Rows of 19 characters at most: short enough for the cover screen, so no row wraps and no group breaks.
        Text(
            t4GroupFingerprint(fingerprint),
            style = Theme[typography][code],
            color = Theme[colors][text],
            modifier = Modifier.fillMaxWidth()
                .background(Theme[colors][surface3], RoundedCornerShape(Theme[radii][radiusSmall]))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

/**
 * [fingerprint] laid out to be compared by eye: OpenSSH's `SHA256:<base64>` as `SHA256:` on a line of its own, then
 * rows of four groups of four (`abcd efgh ijkl mnop`), so it never wraps by width and no group is ever split. Anything
 * else (the relay's grouped hex) is left as it is.
 */
internal fun t4GroupFingerprint(fingerprint: String): String {
    val f = fingerprint.trim()
    if (!f.startsWith("SHA256:")) return f
    val body = f.removePrefix("SHA256:").filterNot { it.isWhitespace() }
    return "SHA256:\n" + body.chunked(4).chunked(4).joinToString("\n") { it.joinToString(" ") }
}

/** What the chosen way in does, right under the selector that names it. */
@Composable
internal fun T4WayDetail(what: String) {
    Text(what, style = Theme[typography][body], color = Theme[colors][text])
}

/** A quiet note under a card's controls. */
@Composable
internal fun T4Note(note: String) {
    Text(note, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
}

/** A check's outcome: an icon and words in the outcome's colour, so it isn't told by colour alone. */
@Composable
internal fun T4Outcome(words: String, ok: Boolean, tone: androidx.compose.ui.graphics.Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
        UnstyledIcon(if (ok) Lucide.CircleCheck else Lucide.TriangleAlert, contentDescription = null, tint = tone, modifier = Modifier.padding(top = 1.dp).size(16.dp))
        Text(words, style = Theme[typography][bodySmall], color = tone)
    }
}

/**
 * A destructive action: the design system's danger button, apart from the card's safe actions, which asks first and
 * says what is lost.
 */
@Composable
internal fun T4Remove(button: String, title: String, detail: String, visible: Boolean, onAsk: () -> Unit, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    // Set apart from the card's safe actions by space and a rule above it.
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
        Button(button, onClick = onAsk, variant = ButtonVariant.Danger, size = ButtonSize.Medium, leadingIcon = Lucide.Trash2)
    }
    if (visible) {
        Dialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = title,
            message = detail,
            actions = {
                Button(stringResource(Res.string.t4_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.t4_remove), onClick = { onDismiss(); onConfirm() }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
            },
        )
    }
}
