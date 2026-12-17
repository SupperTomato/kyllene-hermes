package dev.hermeskotlin.ui.bots

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BadgeAlert
import com.composables.icons.lucide.BadgeCheck
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.models.HiddenTurnRunner
import dev.hermeskotlin.core.models.MODEL_CHECK_PROMPT
import dev.hermeskotlin.core.models.classifyModelCheck
import dev.hermeskotlin.core.models.modelCheckKey
import dev.hermeskotlin.core.settings.ModelCheckResult
import dev.hermeskotlin.core.settings.ModelCheckStatus
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/**
 * The bot editor's model test: one short hidden turn on the bot's profile with its saved model ("Reply with exactly:
 * OK"), after a yes, since it costs a turn. It shows Working with the time it took, Failed with a plain reason, or
 * Untested when the link dropped, and keeps the result per gateway, provider and model. Hidden without the app's
 * objects (previews, tests).
 */
@Composable
internal fun BotModelCheckRow(profile: String, model: String?, provider: String?) {
    val koin = remember { KoinPlatform.getKoinOrNull() } ?: return
    val connection = remember { koin.getOrNull<GatewayConnection>() } ?: return
    val settings = remember { koin.getOrNull<SettingsStore>() } ?: return
    val scope = rememberCoroutineScope()
    val state by connection.state.collectAsState()
    val gateway = (state as? ConnectionState.Connected)?.gateway?.value
    val stored by (settings.settings).collectAsState()
    val modelName = model?.takeIf { it.isNotBlank() }
    val key = if (gateway != null && modelName != null) modelCheckKey(gateway, provider, modelName) else null
    val last = key?.let { stored?.modelsUsage?.modelChecks?.get(it) }
    var asking by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.models_usage_check_title), style = Theme[typography][body], color = Theme[colors][text])
                ModelCheckLine(last, running)
            }
            Button(
                stringResource(Res.string.models_usage_check_run),
                onClick = { asking = true },
                enabled = !running && gateway != null,
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
            )
        }
    }
    Dialog(
        visible = asking,
        onDismissRequest = { asking = false },
        title = stringResource(Res.string.models_usage_check_title),
        message = stringResource(Res.string.models_usage_check_cost, modelName ?: stringResource(Res.string.bots_model_default)),
        actions = {
            Button(stringResource(Res.string.models_usage_cancel), onClick = { asking = false }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.models_usage_run), onClick = {
                asking = false
                running = true
                scope.launch {
                    try {
                        // No model or provider is sent: the bot's profile runs as configured, a named custom provider included.
                        val result = HiddenTurnRunner(connection).run(profile, null, null, MODEL_CHECK_PROMPT)
                        val check = classifyModelCheck(result, Clock.System.now().toEpochMilliseconds())
                        val at = gateway ?: return@launch
                        val checkKey = modelCheckKey(at, provider, result.model ?: modelName ?: "default")
                        settings.update { s -> s.copy(modelsUsage = s.modelsUsage.copy(modelChecks = s.modelsUsage.modelChecks + (checkKey to check))) }
                    } finally {
                        running = false
                    }
                }
            })
        },
    )
}

/** "Working · 1.2 s", "Failed · billing", "Untested", or nothing yet. */
@Composable
internal fun ModelCheckLine(check: ModelCheckResult?, running: Boolean = false) {
    if (running) {
        Text(stringResource(Res.string.models_usage_check_running), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        return
    }
    if (check == null) {
        Text(stringResource(Res.string.models_usage_check_never), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        return
    }
    val (icon, tint, words) = when (check.status) {
        ModelCheckStatus.Working -> Triple(Lucide.BadgeCheck, Theme[colors][success], stringResource(Res.string.models_usage_check_working, ((check.latencyMs ?: 0) / 100 / 10.0).toString()))
        ModelCheckStatus.Failed -> Triple(Lucide.BadgeAlert, Theme[colors][danger], stringResource(Res.string.models_usage_check_failed, checkReason(check.reason)))
        ModelCheckStatus.Untested -> Triple(Lucide.BadgeAlert, Theme[colors][textTertiary], stringResource(Res.string.models_usage_check_untested))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Text(words, style = Theme[typography][bodySmall], color = tint)
    }
}

@Composable
private fun checkReason(reason: String?): String = when (reason) {
    "auth", "auth_failed", "unauthorized" -> stringResource(Res.string.models_usage_reason_auth)
    "billing", "insufficient_credits", "payment_required" -> stringResource(Res.string.models_usage_reason_billing)
    "model_not_found", "model_resolution_failed" -> stringResource(Res.string.models_usage_reason_model)
    "rate_limit", "rate_limited" -> stringResource(Res.string.models_usage_reason_rate)
    "timeout" -> stringResource(Res.string.models_usage_reason_timeout)
    null -> "?"
    else -> reason
}
