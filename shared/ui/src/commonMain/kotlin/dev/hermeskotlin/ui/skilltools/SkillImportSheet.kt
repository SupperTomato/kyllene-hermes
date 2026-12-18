package dev.hermeskotlin.ui.skilltools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.FileArchive
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.capabilities.HubSkill
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.skilltools.SkillImportApi
import dev.hermeskotlin.core.skilltools.SkillImportSupport
import dev.hermeskotlin.core.skilltools.SkillLink
import dev.hermeskotlin.core.skilltools.ZipSkillScan
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.backup.rememberBackupFilePicker
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** A link looked up or a zip scanned, before anything is installed. */
data class SkillImportState(
    val support: SkillImportSupport = SkillImportSupport(),
    val repo: SkillLink? = null,
    val repoSkills: List<HubSkill>? = null,
    val zip: ZipSkillScan? = null,
)

/**
 * Installing a skill from a link or a zip. A link becomes the hub's own identifier and opens in the hub's page, which
 * previews it and runs the gateway's security scan before Install; a zip (on a gateway with the import patch) is
 * scanned there and its findings shown before the user confirms.
 */
class SkillImportViewModel(private val api: SkillImportApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(SkillImportState())
    val state: StateFlow<SkillImportState> = _state.asStateFlow()

    var onInstalled: () -> Unit = {}

    override fun reset() {
        _state.value = SkillImportState()
    }

    /** Asks what the gateway can import; a stock one can't say (404), which means links only. */
    override fun refresh() {
        val url = gateway ?: return
        val p = profile
        viewModelScope.launch {
            val support = (api.support(url, p) as? ApiResult.Success)?.value ?: SkillImportSupport()
            if (gateway == url && profile == p) _state.update { it.copy(support = support) }
        }
    }

    /** Lists the skills in a whole repo, where the gateway can. */
    fun lookUpRepo(link: SkillLink) {
        val repo = link.repo ?: return
        _state.update { it.copy(repo = link, repoSkills = null) }
        act("repo", { url, p -> api.repoSkills(url, p, repo) }) { skills -> _state.update { it.copy(repoSkills = skills) } }
    }

    fun scanZip(bytes: ByteArray) {
        _state.update { it.copy(zip = null) }
        act("zip-scan", { url, p -> api.scanZip(url, p, "skill.zip", bytes) }) { scan -> _state.update { it.copy(zip = scan) } }
    }

    fun installZip() {
        val scan = _state.value.zip ?: return
        if (scan.policy == "block") return
        act("zip-install", { url, p -> api.installZip(url, p, scan.token) }) {
            _state.update { it.copy(zip = null) }
            notify(AdminNotice(res = Res.string.st3_import_zip_installed, args = listOf(scan.name)))
            onInstalled()
        }
    }

    fun clear() = _state.update { it.copy(repo = null, repoSkills = null, zip = null) }
}

@Composable
internal fun SkillImportSheet(gateway: SavedGateway, profile: String?, onDismiss: () -> Unit, openInHub: (HubSkill) -> Unit, onInstalled: () -> Unit) {
    val model: SkillImportViewModel = koinViewModel(key = "st3-import-${profile ?: "default"}")
    LaunchedEffect(gateway, profile) {
        model.onInstalled = onInstalled
        model.unbind()
        model.bind(gateway.gatewayUrl, profile)
    }
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val link = remember { TextFieldState() }
    var badLink by remember { mutableStateOf(false) }
    var askInstall by remember { mutableStateOf(false) }
    var pickError by remember { mutableStateOf<String?>(null) }
    val pickZip = rememberBackupFilePicker(onPicked = { bytes ->
        pickError = null
        model.scanZip(bytes)
    }, onError = { pickError = it.toString() })
    BottomSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.st3_import_title), stringResource(Res.string.st3_import_detail))
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(
                link,
                label = stringResource(Res.string.st3_import_link),
                placeholder = "https://github.com/owner/repo/tree/main/skills/name",
                leadingIcon = Lucide.Link,
                error = if (badLink) stringResource(Res.string.st3_import_bad_link) else null,
                supportingText = stringResource(Res.string.st3_import_link_hint),
            )
            Button(stringResource(Res.string.st3_import_look_up), onClick = {
                val parsed = SkillLink.parse(link.text.toString())
                badLink = parsed == null
                when {
                    parsed == null -> Unit
                    parsed.wholeRepo && state.support.repoScan -> model.lookUpRepo(parsed)
                    else -> openInHub(parsed.asHubSkill())
                }
            }, size = ButtonSize.Small, loading = busy == "repo", enabled = busy == null)
            state.repoSkills?.let { skills ->
                if (skills.isEmpty()) Text(stringResource(Res.string.st3_import_repo_none), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                for (skill in skills) {
                    AdminItemRow(title = skill.name, detail = skill.description.ifBlank { null }) {
                        Button(stringResource(Res.string.st3_import_open_skill), onClick = { openInHub(skill) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                    }
                }
            }
            if (state.support.zip) {
                Text(stringResource(Res.string.st3_import_zip_title), style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.padding(top = 8.dp))
                Button(stringResource(Res.string.st3_import_zip_pick), onClick = pickZip, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.FileArchive, loading = busy == "zip-scan", enabled = busy == null)
                pickError?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
                state.zip?.let { scan -> ZipScanCard(scan) }
            }
            AdminNoticeLine(notice)
        }
        state.zip?.takeIf { it.policy != "block" }?.let {
            AdminButtons {
                Button(stringResource(Res.string.common_cancel), onClick = model::clear, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.st3_import_zip_install), onClick = { askInstall = true }, size = ButtonSize.Small, loading = busy == "zip-install", enabled = busy == null)
            }
        }
    }
    val scan = state.zip
    Dialog(
        visible = askInstall && scan != null,
        onDismissRequest = { askInstall = false },
        title = stringResource(Res.string.st3_import_zip_install),
        message = stringResource(Res.string.st3_import_zip_ask, scan?.name.orEmpty(), scan?.verdict.orEmpty(), scan?.findings?.size ?: 0),
        actions = {
            dev.hermeskotlin.ui.admin.LunaHermesActions(alignment = androidx.compose.ui.Alignment.End) {
                Button(stringResource(Res.string.common_cancel), onClick = { askInstall = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.st3_import_zip_install), onClick = {
                    askInstall = false
                    model.installZip()
                }, size = ButtonSize.Small, variant = if (scan?.findings.isNullOrEmpty()) ButtonVariant.Primary else ButtonVariant.Danger)
            }
        },
    )
}

/** A zip's scan, as the hub shows one: verdict, what the policy says, each finding with where it is. */
@Composable
private fun ZipScanCard(scan: ZipSkillScan) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(scan.name, style = Theme[typography][code], color = Theme[colors][text])
        val tone = when (scan.policy) {
            "block" -> Theme[colors][danger]
            "allow" -> if (scan.findings.isEmpty()) Theme[colors][success] else Theme[colors][textSecondary]
            else -> Theme[colors][textSecondary]
        }
        Text(
            when (scan.policy) {
                "block" -> stringResource(Res.string.st3_import_zip_blocked, scan.policyReason.ifBlank { scan.summary })
                else -> stringResource(Res.string.st3_import_zip_verdict, scan.verdict, scan.summary)
            },
            style = Theme[typography][bodySmall],
            color = tone,
        )
        for (f in scan.findings) {
            Text(
                "${f.severity.replaceFirstChar { it.uppercase() }} · ${f.file}${if (f.line > 0) ":${f.line}" else ""} · ${f.description}",
                style = Theme[typography][bodySmall],
                color = if (f.severity == "critical" || f.severity == "high") Theme[colors][danger] else Theme[colors][textSecondary],
            )
        }
        if (scan.skillMd.isNotBlank()) AdminOutput(scan.skillMd.lines().take(30))
    }
}
