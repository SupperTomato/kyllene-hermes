package dev.hermeskotlin.ui.automation

import dev.hermeskotlin.designsystem.components.skyBackground

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource

/** What the Tasker action's settings screen edits; the Android side turns it into the host's bundle. */
data class TaskerActionForm(
    val prompt: String = "",
    val profile: String = "",
    val chatId: String = "",
    val timeoutSeconds: Int = 60,
    val speak: Boolean = false,
)

/** The seconds typed for the wait, within [min]..[max]; [fallback] when it isn't a number. */
fun taskerTimeoutFrom(typed: String, fallback: Int, min: Int = 5, max: Int = 30 * 60): Int =
    typed.trim().toIntOrNull()?.coerceIn(min, max) ?: fallback

/**
 * The settings of Herald's Tasker action (after l3ad3r1's Hermes-Agent-Android TaskerPluginActivity): the prompt, the
 * profile or chat it goes to, how long to wait and whether to read the reply aloud. [host] is the automation app that
 * opened it (null when it can't be told, and then nothing can be saved); saving lets it send prompts unless it already
 * may ([approved]).
 */
@Composable
fun TaskerActionScreen(
    host: String?,
    approved: Boolean,
    initial: TaskerActionForm,
    onSave: (TaskerActionForm) -> Unit,
    onCancel: () -> Unit,
) {
    AutomationThemed { TaskerActionContent(host, approved, initial, onSave, onCancel) }
}

/** [TaskerActionScreen] inside a theme already given (snapshots give theirs). */
@Composable
internal fun TaskerActionContent(
    host: String?,
    approved: Boolean,
    initial: TaskerActionForm,
    onSave: (TaskerActionForm) -> Unit,
    onCancel: () -> Unit,
) {
    run {
        val prompt = rememberTextFieldState(initial.prompt)
        val profile = rememberTextFieldState(initial.profile)
        val chat = rememberTextFieldState(initial.chatId)
        val timeout = rememberTextFieldState(initial.timeoutSeconds.toString())
        var speak by remember { mutableStateOf(initial.speak) }
        Column(
            Modifier
                .fillMaxSize()
                .skyBackground()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(Res.string.port2_automation_tasker_title), style = Theme[typography][title], color = Theme[colors][text], modifier = Modifier.padding(horizontal = 12.dp))
            if (host == null) {
                Text(stringResource(Res.string.port2_automation_tasker_no_host), style = Theme[typography][body], color = Theme[colors][textSecondary])
                Button(stringResource(Res.string.common_cancel), onClick = onCancel, variant = ButtonVariant.Ghost)
                return@Column
            }
            Text(
                if (approved) stringResource(Res.string.port2_automation_tasker_approved, host)
                else stringResource(Res.string.port2_automation_tasker_approve, host),
                style = Theme[typography][body],
                color = Theme[colors][textSecondary],
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            TextField(
                prompt,
                Modifier.fillMaxWidth(),
                label = stringResource(Res.string.port2_automation_tasker_prompt),
                placeholder = stringResource(Res.string.port2_automation_tasker_prompt_hint),
                singleLine = false,
                maxLines = 8,
            )
            TextField(
                profile,
                Modifier.fillMaxWidth(),
                label = stringResource(Res.string.port2_automation_tasker_profile),
                supportingText = stringResource(Res.string.port2_automation_tasker_profile_hint),
            )
            TextField(
                chat,
                Modifier.fillMaxWidth(),
                label = stringResource(Res.string.port2_automation_tasker_chat),
                supportingText = stringResource(Res.string.port2_automation_tasker_chat_hint),
            )
            TextField(
                timeout,
                Modifier.fillMaxWidth(),
                label = stringResource(Res.string.port2_automation_tasker_timeout),
            )
            SwitchRow(
                title = stringResource(Res.string.port2_automation_tasker_speak),
                detail = stringResource(Res.string.port2_automation_tasker_speak_detail),
                checked = speak,
                onCheckedChange = { speak = it },
            )
            Text(stringResource(Res.string.port2_automation_tasker_variables), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, androidx.compose.ui.Alignment.End)) {
                Button(stringResource(Res.string.common_cancel), onClick = onCancel, variant = ButtonVariant.Ghost)
                Button(
                    stringResource(if (approved) Res.string.port2_automation_tasker_save else Res.string.port2_automation_tasker_allow_save),
                    enabled = prompt.text.isNotBlank(),
                    onClick = {
                        onSave(
                            TaskerActionForm(
                                prompt = prompt.text.toString(),
                                profile = profile.text.toString().trim(),
                                chatId = chat.text.toString().trim(),
                                timeoutSeconds = taskerTimeoutFrom(timeout.text.toString(), initial.timeoutSeconds),
                                speak = speak,
                            ),
                        )
                    },
                )
            }
        }
    }
}
