package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.ClipboardCopy
import com.composables.icons.lucide.FileCog
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Ruler
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.CliExecResult
import dev.hermeskotlin.core.admin.DoctorArea
import dev.hermeskotlin.core.admin.DoctorCheck
import dev.hermeskotlin.core.admin.DoctorOutput
import dev.hermeskotlin.core.admin.DoctorRemedy
import dev.hermeskotlin.core.admin.DoctorStatus
import dev.hermeskotlin.core.admin.GpuCard
import dev.hermeskotlin.core.admin.GpuTelemetry
import dev.hermeskotlin.core.admin.HostAwake
import dev.hermeskotlin.core.admin.HostExtrasApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private val DoctorArea.title: StringResource
    get() = when (this) {
        DoctorArea.ModelKeys -> Res.string.gwa3_doctor_area_model
        DoctorArea.Tools -> Res.string.gwa3_doctor_area_tools
        DoctorArea.Browser -> Res.string.gwa3_doctor_area_browser
        DoctorArea.Computer -> Res.string.gwa3_doctor_area_computer
        DoctorArea.Gateway -> Res.string.gwa3_doctor_area_gateway
        DoctorArea.Security -> Res.string.gwa3_doctor_area_security
        DoctorArea.Data -> Res.string.gwa3_doctor_area_data
    }

/**
 * A finished doctor run read into areas: each area's worst result, its problems with a fix where one is known (a
 * page here, a `hermes …` command to run after asking, or the command to copy for someone at the machine), and the
 * raw log behind a switch. Output that isn't doctor's shows as the plain log.
 */
@Composable
internal fun DoctorResultsSection(
    action: FollowedAction,
    remedyRun: Pair<String, CliExecResult>?,
    busy: String?,
    confirm: AdminConfirmState,
    canRunHermes: Boolean,
    onRunHermes: (List<String>) -> Unit,
    onOpen: (AdminSection) -> Unit,
) {
    val lines = action.status?.lines.orEmpty()
    val report = androidx.compose.runtime.remember(lines) { DoctorOutput.parse(lines) }
    if (!report.readable) {
        FollowedActionSection(action)
        return
    }
    var raw by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Section(stringResource(Res.string.gwa3_doctor_title)) {
        AdminValueRow(
            stringResource(Res.string.gwa3_doctor_summary),
            if (report.warnings + report.failures == 0) stringResource(Res.string.gwa3_doctor_all_ok)
            else stringResource(Res.string.gwa3_doctor_counts, report.failures, report.warnings),
            valueColor = when {
                report.failures > 0 -> Theme[colors][danger]
                report.warnings > 0 -> Theme[colors][warning]
                else -> Theme[colors][success]
            },
        )
        Divider()
        SwitchRow(stringResource(Res.string.gwa3_doctor_raw), null, checked = raw, onCheckedChange = { raw = it })
    }
    if (raw) {
        FollowedActionSection(action)
        return
    }
    for (group in DoctorOutput.group(report)) {
        Section(stringResource(group.area.title)) {
            val problems = group.checks.filter { it.status != DoctorStatus.Ok }
            val fine = group.checks.size - problems.size
            if (fine > 0) AdminValueRow(stringResource(Res.string.gwa3_doctor_passed), stringResource(Res.string.gwa3_doctor_passed_value, fine), valueColor = Theme[colors][success])
            problems.forEachIndexed { i, check ->
                if (i > 0 || fine > 0) Divider()
                DoctorFinding(check, busy, confirm, canRunHermes, onRunHermes, onOpen) { text -> scope.launch { clipboard.setClipEntry(plainTextClipEntry(text)) } }
            }
        }
    }
    if (report.issues.isNotEmpty() && canRunHermes) {
        Section(stringResource(Res.string.gwa3_doctor_fix_title)) {
            AdminHint(stringResource(Res.string.gwa3_doctor_fix_hint))
            AdminButtons {
                val fix = stringResource(Res.string.gwa3_doctor_fix)
                val ask = AdminAsk(fix, stringResource(Res.string.gwa3_doctor_fix_detail), fix) { onRunHermes(listOf("doctor", "--fix")) }
                Button(fix, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, leadingIcon = Lucide.Play, enabled = busy == null, loading = busy == "remedy")
            }
        }
    }
    remedyRun?.let { (line, result) ->
        Section(line) { AdminOutput((result.hint ?: result.output).lines().takeLast(80)) }
    }
}

@Composable
private fun DoctorFinding(
    check: DoctorCheck,
    busy: String?,
    confirm: AdminConfirmState,
    canRunHermes: Boolean,
    onRunHermes: (List<String>) -> Unit,
    onOpen: (AdminSection) -> Unit,
    copy: (String) -> Unit,
) {
    val color = if (check.status == DoctorStatus.Fail) Theme[colors][danger] else Theme[colors][warning]
    val detail = (listOf(check.detail) + check.info).filter { it.isNotBlank() }.joinToString("\n")
    AdminItemRow(title = check.text, detail = detail, extra = if (check.status == DoctorStatus.Fail) "✗" else "⚠", extraColor = color)
    when (val remedy = DoctorOutput.remedy(check)) {
        is DoctorRemedy.SetKey -> AdminButtons {
            Button(
                remedy.envVar?.let { stringResource(Res.string.gwa3_doctor_set_key, it) } ?: stringResource(Res.string.gwa3_doctor_open_keys),
                onClick = { onOpen(AdminSection.Keys) },
                size = ButtonSize.Small,
                variant = ButtonVariant.Secondary,
            )
        }
        DoctorRemedy.McpServers -> AdminButtons {
            Button(stringResource(Res.string.gwa3_doctor_open_mcp), onClick = { onOpen(AdminSection.Mcp) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
        }
        is DoctorRemedy.RunHermes -> AdminButtons {
            if (canRunHermes) {
                val title = stringResource(Res.string.gwa3_doctor_run, remedy.line)
                val ask = AdminAsk(title, stringResource(Res.string.gwa3_doctor_run_detail, remedy.line), stringResource(Res.string.gwa3_run)) { onRunHermes(remedy.argv) }
                Button(title, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Play, enabled = busy == null)
            }
            Button(stringResource(Res.string.gwa3_copy), onClick = { copy(remedy.line) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.ClipboardCopy)
        }
        is DoctorRemedy.AtTheHost -> {
            AdminHint(stringResource(Res.string.gwa3_doctor_at_host))
            remedy.command?.let { command ->
                AdminValueRow(stringResource(Res.string.gwa3_doctor_command), command, mono = true)
                AdminButtons {
                    Button(stringResource(Res.string.gwa3_copy), onClick = { copy(command) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.ClipboardCopy)
                }
            }
        }
        null -> Unit
    }
}
