package dev.hermeskotlin.ui.approvals3

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleStop
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.approvals3.AgentCallLogEntry
import dev.hermeskotlin.core.approvals3.AgentCallLogOutcome
import dev.hermeskotlin.core.approvals3.AgentCallsLog
import dev.hermeskotlin.core.approvals3.Approvals3Rule
import dev.hermeskotlin.core.approvals3.Approvals3RuleKind
import dev.hermeskotlin.core.approvals3.Approvals3RulesApi
import dev.hermeskotlin.core.approvals3.Approvals3RulesPage
import dev.hermeskotlin.core.approvals3.EmergencyStop
import dev.hermeskotlin.core.approvals3.EmergencyStopAction
import dev.hermeskotlin.core.approvals3.EmergencyStopEvent
import dev.hermeskotlin.core.approvals3.EmergencyStopLevel
import dev.hermeskotlin.core.approvals3.EmergencyStopReport
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.launch
import dev.hermeskotlin.ui.components.localMoment
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Approvals and calls › Always-allow rules: what each "Always allow" let through (Hermes's
 * `command_allowlist`), with what kind of rule it is and, with the gateway plugin, a note and an expiry date. A rule is
 * removed only after a confirm; one can be added by hand.
 */
@Composable
internal fun Approvals3RulesPage(gateway: SavedGateway, profile: String?, onBack: () -> Unit) {
    val api = remember { approvals3Koin<Approvals3RulesApi>() }
    val url = remember(gateway.url) { GatewayUrl.parseOrNull(gateway.url) }
    var page by remember { mutableStateOf<Approvals3RulesPage?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var removing by remember { mutableStateOf<Approvals3Rule?>(null) }
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) {
        if (api == null || url == null) return@LaunchedEffect
        when (val loaded = api.load(url, profile)) {
            is ApiResult.Success -> {
                page = loaded.value
                failed = false
            }
            else -> failed = true
        }
    }
    Approvals3PageFrame(stringResource(Res.string.approvals3_rules), onBack) {
        Text(stringResource(Res.string.approvals3_rules_intro), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        val shown = page
        when {
            api == null || url == null -> Text(stringResource(Res.string.approvals3_rules_unavailable), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            failed && shown == null -> Text(stringResource(Res.string.approvals3_rules_failed), style = Theme[typography][bodySmall], color = Theme[colors][warning])
            shown == null -> Spinner()
            else -> {
                Section(stringResource(Res.string.approvals3_rules)) {
                    if (shown.rules.isEmpty()) {
                        Text(stringResource(Res.string.approvals3_rules_none), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(12.dp))
                    }
                    shown.rules.forEachIndexed { i, rule ->
                        if (i > 0) Divider()
                        Approvals3RuleRow(rule, onRemove = { removing = rule })
                    }
                }
                if (!shown.notesSupported) {
                    Text(stringResource(Res.string.approvals3_rules_no_plugin), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
                Button(stringResource(Res.string.approvals3_rules_add), onClick = { adding = true }, variant = ButtonVariant.Outline, leadingIcon = Lucide.Plus)
            }
        }
    }
    val target = removing
    Dialog(
        visible = target != null,
        onDismissRequest = { removing = null },
        title = stringResource(Res.string.approvals3_rules_remove_title),
        message = target?.let { stringResource(Res.string.approvals3_rules_remove_message, it.text) },
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { removing = null }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.approvals3_rules_remove), onClick = {
                removing = null
                val rule = target ?: return@Button
                if (api != null && url != null) scope.launch {
                    val result = api.remove(url, profile, rule.text)
                    failed = result !is ApiResult.Success
                    reload++
                }
            })
        },
    )
    val typed = remember { TextFieldState() }
    Dialog(
        visible = adding,
        onDismissRequest = { adding = false },
        title = stringResource(Res.string.approvals3_rules_add),
        message = stringResource(Res.string.approvals3_rules_add_message),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { adding = false }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.approvals3_rules_add_confirm), enabled = typed.text.isNotBlank(), onClick = {
                adding = false
                val rule = typed.text.toString()
                typed.clearText()
                if (api != null && url != null) scope.launch {
                    failed = api.add(url, profile, rule) !is ApiResult.Success
                    reload++
                }
            })
        },
    ) {
        TextField(state = typed, placeholder = stringResource(Res.string.approvals3_rules_add_hint))
    }
}

@Composable
private fun Approvals3RuleRow(rule: Approvals3Rule, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val shownText = if (rule.kind == Approvals3RuleKind.Pattern) approvals3Reason(rule.text) else rule.text
            Text(shownText, style = Theme[typography][if (rule.kind == Approvals3RuleKind.Pattern) bodySmall else code], color = Theme[colors][text])
            Text(
                stringResource(
                    when (rule.kind) {
                        Approvals3RuleKind.Pattern -> Res.string.approvals3_rule_kind_pattern
                        Approvals3RuleKind.Glob -> Res.string.approvals3_rule_kind_glob
                        Approvals3RuleKind.Command -> Res.string.approvals3_rule_kind_command
                    },
                ),
                style = Theme[typography][caption],
                color = Theme[colors][if (rule.kind == Approvals3RuleKind.Command) textTertiary else warning],
            )
            rule.note?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textSecondary]) }
            rule.expiresAt?.let { Text(stringResource(Res.string.approvals3_rule_expires, approvals3Date(it * 1_000)), style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
        }
        IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.approvals3_rules_remove_spoken, rule.text), onClick = onRemove)
    }
}

/** A day and time in this device's zone, `2026-12-17 14:05`. */
internal fun approvals3Date(epochMillis: Long): String {
    val t = localMoment(epochMillis)
    fun two(n: Int) = n.toString().padStart(2, '0')
    return "${t.year}-${two(t.month)}-${two(t.day)} ${two(t.hour)}:${two(t.minute)}"
}

/**
 * Settings › Approvals and calls › Emergency stop: engage it for phone actions only or for everything, see what it
 * stopped and what it couldn't reach, try the gateway again, resume (after a confirm), and the log of each step.
 */
@Composable
internal fun Approvals3EmergencyStopPage(onBack: () -> Unit) {
    val stop = remember { approvals3Koin<EmergencyStop>() }
    Approvals3PageFrame(stringResource(Res.string.approvals3_stop_title), onBack) {
        if (stop == null) {
            Text(stringResource(Res.string.approvals3_stop_unavailable), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            return@Approvals3PageFrame
        }
        Approvals3EmergencyStopControls(stop)
    }
}

/** The stop's controls and log; also drawn where the stop is reached from elsewhere. */
@Composable
internal fun Approvals3EmergencyStopControls(stop: EmergencyStop) {
    val state by stop.state.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var resumeAsked by remember { mutableStateOf(false) }
    LaunchedEffect(stop) { stop.load() }
    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } finally {
                busy = false
            }
        }
    }
    Text(stringResource(Res.string.approvals3_stop_intro), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
    Text(
        stringResource(
            when (state.level) {
                EmergencyStopLevel.Off -> Res.string.approvals3_stop_state_off
                EmergencyStopLevel.PhoneActions -> Res.string.approvals3_stop_on_phone
                EmergencyStopLevel.Everything -> Res.string.approvals3_stop_on_all
            },
        ),
        style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold),
        color = Theme[colors][if (state.engaged) danger else text],
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.level != EmergencyStopLevel.Everything) {
            Button(
                stringResource(Res.string.approvals3_stop_all),
                onClick = { run { stop.engage(EmergencyStopLevel.Everything) } },
                variant = ButtonVariant.Danger,
                leadingIcon = Lucide.CircleStop,
                loading = busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!state.engaged) {
            Button(
                stringResource(Res.string.approvals3_stop_phone),
                onClick = { run { stop.engage(EmergencyStopLevel.PhoneActions) } },
                variant = ButtonVariant.Outline,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.engaged) {
            if (state.level == EmergencyStopLevel.Everything && state.lastReport?.gatewayUnreached == true) {
                Button(stringResource(Res.string.approvals3_stop_retry), onClick = { run { stop.engage(EmergencyStopLevel.Everything) } }, variant = ButtonVariant.Outline, modifier = Modifier.fillMaxWidth())
            }
            Button(stringResource(Res.string.approvals3_stop_resume), onClick = { resumeAsked = true }, variant = ButtonVariant.Outline, enabled = !busy, modifier = Modifier.fillMaxWidth())
        }
    }
    state.lastReport?.let { Approvals3StopReport(it) }
    if (state.pausedJobs.isNotEmpty() && !state.engaged) {
        Text(
            stringResource(Res.string.approvals3_stop_still_paused, state.pausedJobs.joinToString { it.name.ifBlank { it.id } }),
            style = Theme[typography][caption],
            color = Theme[colors][warning],
        )
    }
    if (state.log.isNotEmpty()) {
        Section(stringResource(Res.string.approvals3_stop_log)) {
            state.log.asReversed().forEachIndexed { i, event ->
                if (i > 0) Divider()
                Approvals3StopLogRow(event)
            }
        }
    }
    Dialog(
        visible = resumeAsked,
        onDismissRequest = { resumeAsked = false },
        title = stringResource(Res.string.approvals3_stop_resume_title),
        message = stringResource(Res.string.approvals3_stop_resume_message),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { resumeAsked = false }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.approvals3_stop_resume), onClick = {
                resumeAsked = false
                run { stop.resume() }
            })
        },
    )
}

/** What the last step did, a line each: what stopped, and what couldn't be reached. */
@Composable
internal fun Approvals3StopReport(report: EmergencyStopReport) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val lines = buildList {
            add(stringResource(Res.string.approvals3_report_phone, report.phoneActionsStopped))
            if (report.turnsInterrupted > 0) add(stringResource(Res.string.approvals3_report_turns, report.turnsInterrupted))
            if (report.jobsPaused > 0) add(stringResource(Res.string.approvals3_report_paused, report.jobsPaused))
            if (report.jobsResumed > 0) add(stringResource(Res.string.approvals3_report_resumed, report.jobsResumed))
        }
        lines.forEach { Text(it, style = Theme[typography][caption], color = Theme[colors][textSecondary]) }
        if (report.gatewayUnreached) Text(stringResource(Res.string.approvals3_report_unreached), style = Theme[typography][caption], color = Theme[colors][warning])
        if (report.failures.isNotEmpty()) {
            Text(stringResource(Res.string.approvals3_report_failed, report.failures.joinToString()), style = Theme[typography][caption], color = Theme[colors][warning])
        }
    }
}

@Composable
private fun Approvals3StopLogRow(event: EmergencyStopEvent) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            stringResource(
                when (event.action) {
                    EmergencyStopAction.Engaged -> Res.string.approvals3_log_engaged
                    EmergencyStopAction.Raised -> Res.string.approvals3_log_raised
                    EmergencyStopAction.Resumed -> Res.string.approvals3_log_resumed
                    EmergencyStopAction.GatewayRetried -> Res.string.approvals3_log_retried
                },
            ) + " · " + approvals3Date(event.at),
            style = Theme[typography][bodySmall],
            color = Theme[colors][text],
        )
        if (event.detail.isNotBlank()) Text(event.detail, style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

/** Settings › Approvals and calls › Recent calls: the calls the agent placed and how each ended; a tap opens its chat. */
@Composable
internal fun Approvals3RecentCallsPage(onBack: () -> Unit) {
    val log = remember { approvals3Koin<AgentCallsLog>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(log) { log?.load() }
    val entries = log?.entries?.collectAsState()?.value.orEmpty()
    Approvals3PageFrame(stringResource(Res.string.approvals3_recent_calls), onBack) {
        if (entries.isEmpty()) {
            Text(stringResource(Res.string.approvals3_calls_none), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        } else {
            Section(stringResource(Res.string.approvals3_recent_calls)) {
                entries.forEachIndexed { i, entry ->
                    if (i > 0) Divider()
                    Approvals3CallRow(entry)
                }
            }
            Button(stringResource(Res.string.approvals3_calls_clear), onClick = { scope.launch { log?.clear() } }, variant = ButtonVariant.Ghost)
        }
    }
}

@Composable
private fun Approvals3CallRow(entry: AgentCallLogEntry) {
    val callBack = remember { approvals3Koin<Approvals3CallBack>() }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.caller, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][if (entry.outcome == AgentCallLogOutcome.Missed) danger else text])
            Text(entry.reason, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 2)
            val how = stringResource(
                when (entry.outcome) {
                    AgentCallLogOutcome.Answered -> Res.string.approvals3_call_answered
                    AgentCallLogOutcome.Declined -> Res.string.approvals3_call_declined
                    AgentCallLogOutcome.Missed -> Res.string.approvals3_call_missed
                    AgentCallLogOutcome.Busy -> Res.string.approvals3_call_busy
                    AgentCallLogOutcome.Quiet -> Res.string.approvals3_call_quiet
                },
            )
            Text(listOfNotNull(how, entry.note, approvals3Date(entry.at)).joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        if (callBack != null && entry.chatId != null) {
            Button(stringResource(Res.string.approvals3_call_back), onClick = { callBack.callBack(entry) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
    }
}

/** Calls the agent back in the chat a call came from: Android's live call there. None on the desktop. */
fun interface Approvals3CallBack {
    fun callBack(entry: AgentCallLogEntry)
}
