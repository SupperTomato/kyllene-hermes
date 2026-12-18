package dev.hermeskotlin.ui.sensitivecontrol

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * The code block action while Settings › Phone › Sensitive powers › Run in Termux is on (phone only), for
 * [LocalCodeBlockAction]; null otherwise, so code blocks stay as they were.
 */
fun sensitiveTermuxCodeAction(on: Boolean): (@Composable (String, String?) -> Unit)? = if (on && !isDesktop) SENSITIVE_TERMUX_ACTION else null

private val SENSITIVE_TERMUX_ACTION: @Composable (String, String?) -> Unit = { code, language -> SensitiveTermuxRun(code, language) }

/**
 * "Run in Termux on this phone" in a code block's header, for blocks Termux can run: the tap opens a dialog with the
 * exact code, and only its Run hands it to Termux, in a visible session. Nothing runs from a reply on its own, and
 * nothing comes back into the chat.
 */
@Composable
private fun SensitiveTermuxRun(code: String, language: String?) {
    // Read once per block; an odd block leaves the header as it was.
    val command = remember(code, language) { runCatching { sensitiveTermuxCommand(code, language) }.getOrNull() } ?: return
    var open by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.sc_termux_run)
    val tint = Theme[colors][textTertiary]
    Box(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(Theme[radii][radiusSmall])).handCursor()
            .clickable(role = Role.Button, onClickLabel = label) { open = true }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.background(Theme[colors][surface3], CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UnstyledIcon(Lucide.Play, contentDescription = null, tint = tint, modifier = Modifier.size(11.dp))
            Text(label, style = Theme[typography][caption], color = tint)
        }
    }
    // Composed only once opened: every code block of every reply has this action.
    if (open) SensitiveTermuxDialog(command, onDismiss = { open = false })
}

@Composable
private fun SensitiveTermuxDialog(command: SensitiveTermuxCommand, onDismiss: () -> Unit) {
    val runner = rememberSensitiveTermuxRunner()
    var failed by remember { mutableStateOf<SensitiveTermuxFailure?>(null) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copy = { scope.launch { runCatching { clipboard.setClipEntry(plainTextClipEntry(command.code)) } }; Unit }
    val message = when {
        runner == null || !runner.installed -> stringResource(Res.string.sc_termux_missing)
        !runner.allowed -> stringResource(Res.string.sc_termux_not_allowed)
        else -> stringResource(Res.string.sc_termux_confirm)
    }
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.sc_termux_title),
        message = message,
        actions = {
            Button(stringResource(Res.string.sc_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            when {
                runner == null || !runner.installed -> Button(stringResource(Res.string.sc_copy), onClick = { copy(); onDismiss() })
                !runner.allowed -> Button(stringResource(Res.string.sc_termux_allow), onClick = { runner.ask() })
                else -> Button(stringResource(Res.string.sc_termux_run_button), onClick = {
                    val why = runner.run(command)
                    if (why == null) onDismiss() else failed = why
                })
            }
        },
    ) {
        // The exact code that runs, whole: scrolled, never cut.
        Box(
            Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(RoundedCornerShape(Theme[radii][radiusSmall]))
                .background(Theme[colors][well]).verticalScroll(rememberScrollState()),
        ) {
            Box(Modifier.horizontalScroll(rememberScrollState()).padding(10.dp)) {
                Text(command.code, style = Theme[typography][code], color = Theme[colors][text])
            }
        }
        Text(stringResource(Res.string.sc_termux_where), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        failed?.let { why ->
            val said = when (why) {
                SensitiveTermuxFailure.Missing -> stringResource(Res.string.sc_termux_missing)
                SensitiveTermuxFailure.NotAllowed -> stringResource(Res.string.sc_termux_not_allowed)
                SensitiveTermuxFailure.Refused -> stringResource(Res.string.sc_termux_refused)
            }
            Text(said, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
    }
}
