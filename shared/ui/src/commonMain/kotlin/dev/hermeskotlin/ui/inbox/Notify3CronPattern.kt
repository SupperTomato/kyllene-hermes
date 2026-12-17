package dev.hermeskotlin.ui.inbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Filter
import com.composables.icons.lucide.Lucide
import com.composeunstyled.UnstyledIcon
import androidx.compose.foundation.layout.size
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.notify3.notify3CronKey
import dev.hermeskotlin.core.notify3.notify3PatternValid
import dev.hermeskotlin.core.notify3.withCronPattern
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.resetTo
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Under a job set to Notify: "Only when the report matches", a pattern its run's report must contain for the run to
 * notify (kept on this phone, Notify3Prefs.kt). The run still goes into the Inbox either way. Shown only where the
 * app's settings are at hand.
 */
@Composable
internal fun Notify3CronPatternRow(job: CronJob) {
    val store = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull() } ?: return
    val prefs by store.settings.collectAsState()
    val bot = job.profile ?: "default"
    val pattern = prefs?.cronNotifyPatterns?.get(notify3CronKey(bot, job.id)).orEmpty()
    var editing by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 36.dp).clickable { editing = true },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Filter, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.notify3_cron_match), style = Theme[typography][bodySmall], color = Theme[colors][text])
            Text(
                if (pattern.isBlank()) stringResource(Res.string.notify3_cron_match_every) else stringResource(Res.string.notify3_cron_match_when, pattern),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
                maxLines = 2,
            )
        }
    }
    Notify3CronPatternDialog(editing, pattern, onDismiss = { editing = false }) { typed ->
        editing = false
        store.update { it.withCronPattern(bot, job.id, typed) }
    }
}

/** The pattern typed in: blank notifies every run; one that isn't a regular expression is looked for as plain text. */
@Composable
private fun Notify3CronPatternDialog(visible: Boolean, current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val field = rememberTextFieldState(current)
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(visible) { if (visible) field.resetTo(current, inputMode) }
    val typed = field.text.toString()
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.notify3_cron_match),
        message = stringResource(Res.string.notify3_cron_match_detail),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.app_save), onClick = { onSave(typed) }, size = ButtonSize.Small)
        },
    ) {
        TextField(
            state = field,
            placeholder = "down|error|price < 100",
            error = if (typed.isNotBlank() && !notify3PatternValid(typed)) stringResource(Res.string.notify3_cron_match_plain) else null,
            autofocus = true,
        )
    }
}
