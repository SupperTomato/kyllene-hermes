package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.SquarePen
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.OpsArea
import dev.hermeskotlin.core.admin.OpsCatalog
import dev.hermeskotlin.core.admin.OpsField
import dev.hermeskotlin.core.admin.OpsInput
import dev.hermeskotlin.core.admin.OpsOperation
import dev.hermeskotlin.core.admin.OpsRunner
import dev.hermeskotlin.core.admin.adminPrettyText
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonNull
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** What the last operation answered: which one, and the answer as text. */
data class OpsResult(val operation: OpsOperation, val text: String)

data class OpsUiState(val query: String = "", val result: OpsResult? = null)

/** The operations console: any catalogued route or method, run from a form the user fills and sends. */
class OpsViewModel(private val runner: OpsRunner, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(OpsUiState())
    val state: StateFlow<OpsUiState> = _state.asStateFlow()

    override fun reset() {
        _state.update { it.copy(result = null) }
    }

    override fun refresh() = Unit

    fun search(query: String) = _state.update { it.copy(query = query) }

    fun run(op: OpsOperation, values: Map<String, String>) = act(op.signature, { url, p -> runner.run(url, p, op, values) }) { answer ->
        val text = if (answer == JsonNull) "" else answer.adminPrettyText()
        _state.update { it.copy(result = OpsResult(op, text)) }
        notify(AdminNotice(res = Res.string.gwa3_ops_ran, args = listOf(op.label)))
    }

    fun clearResult() = _state.update { it.copy(result = null) }

    companion object {
        /** The chip that leaves an optional choice unset. */
        const val UNSET = "—"

        /** A form's values as the console sends them: [UNSET] is no value. */
        fun cleaned(values: Map<String, String>): Map<String, String> = values.mapValues { (_, v) -> if (v == UNSET) "" else v }
    }
}

private val OpsArea.title: StringResource
    get() = when (this) {
        OpsArea.Gateway -> Res.string.gwa3_area_gateway
        OpsArea.Models -> Res.string.gwa3_area_models
        OpsArea.Plugins -> Res.string.gwa3_area_plugins
        OpsArea.Connections -> Res.string.gwa3_area_connections
        OpsArea.Memory -> Res.string.gwa3_area_memory
        OpsArea.Learning -> Res.string.gwa3_area_learning
        OpsArea.Library -> Res.string.gwa3_area_library
        OpsArea.Schedules -> Res.string.gwa3_area_schedules
        OpsArea.Projects -> Res.string.gwa3_area_projects
        OpsArea.Git -> Res.string.gwa3_area_git
        OpsArea.Boards -> Res.string.gwa3_area_boards
        OpsArea.Delegation -> Res.string.gwa3_area_delegation
        OpsArea.Messaging -> Res.string.gwa3_area_messaging
        OpsArea.Pairing -> Res.string.gwa3_area_pairing
        OpsArea.Profiles -> Res.string.gwa3_area_profiles
        OpsArea.Rooms -> Res.string.gwa3_area_rooms
        OpsArea.Display -> Res.string.gwa3_area_display
        OpsArea.Pets -> Res.string.gwa3_area_pets
        OpsArea.Recovery -> Res.string.gwa3_area_recovery
    }

@Composable
internal fun OperationsPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: OpsViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val forms = rememberAdminForm()
    var openArea by rememberSaveable(gateway.toString()) { mutableStateOf<String?>(null) }
    val search = rememberTextFieldState(state.query)
    LaunchedEffect(search) { snapshotFlow { search.text.toString() }.collect(model::search) }
    val area = openArea?.let { n -> OpsArea.entries.firstOrNull { it.name == n } }
    dev.hermeskotlin.ui.PlatformBackHandler(enabled = area != null) { openArea = null }
    AdminScaffold(area?.let { stringResource(it.title) } ?: stringResource(Res.string.gwa3_ops), onBack = { if (area != null) openArea = null else onBack() }, subtitle = profile) {
        AdminNoticeLine(notice)
        state.result?.let { result ->
            Section(stringResource(Res.string.gwa3_ops_result, result.operation.label)) {
                if (result.operation.confidential) AdminHint(stringResource(Res.string.gwa3_ops_confidential))
                AdminOutput(result.text.ifBlank { stringResource(Res.string.gwa3_ops_empty) }.lines().take(OPS_MAX_LINES))
                AdminButtons { Button(stringResource(Res.string.gwa3_clear), onClick = model::clearResult, size = ButtonSize.Small, variant = ButtonVariant.Ghost) }
            }
        }
        if (area == null) {
            AdminHint(stringResource(Res.string.gwa3_ops_intro))
            TextField(
                state = search,
                modifier = Modifier.fillMaxWidth(),
                placeholder = stringResource(Res.string.gwa3_ops_search),
                leadingIcon = Lucide.Search,
                clearable = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
            if (state.query.isNotBlank()) {
                val found = OpsCatalog.search(state.query)
                Section(stringResource(Res.string.gwa3_ops_found, found.size)) {
                    found.take(60).forEachIndexed { i, (_, op) ->
                        if (i > 0) Divider()
                        OperationRow(op, busy, forms, model)
                    }
                }
            } else {
                Section(stringResource(Res.string.gwa3_ops)) {
                    OpsCatalog.areas.forEachIndexed { i, (a, ops) ->
                        if (i > 0) Divider()
                        dev.hermeskotlin.ui.settings.NavRow(stringResource(a.title), stringResource(Res.string.gwa3_ops_count, ops.size), Lucide.BookOpen, onClick = { openArea = a.name })
                    }
                }
            }
        } else {
            val ops = OpsCatalog.areas.firstOrNull { it.first == area }?.second.orEmpty()
            Section(stringResource(area.title)) {
                ops.forEachIndexed { i, op ->
                    if (i > 0) Divider()
                    OperationRow(op, busy, forms, model)
                }
            }
        }
    }
    AdminFormDialog(forms.form, forms::dismiss)
}

private const val OPS_MAX_LINES = 600

@Composable
private fun OperationRow(op: OpsOperation, busy: String?, forms: AdminFormState, model: OpsViewModel) {
    val form = opsForm(op) { values -> model.run(op, OpsViewModel.cleaned(values)) }
    AdminItemRow(
        title = op.label,
        detail = op.signature,
        extra = if (op.readOnly) stringResource(Res.string.gwa3_ops_reads) else stringResource(Res.string.gwa3_ops_changes),
        extraColor = if (op.readOnly) null else Theme[colors][warning],
    ) {
        if (busy == op.signature) Spinner() else IconButton(Lucide.SquarePen, contentDescription = op.label, onClick = { forms.open(form) }, enabled = busy == null)
    }
}

/** The operation's fields as a form; its button sends it, so it's also the confirmation. */
@Composable
private fun opsForm(op: OpsOperation, onRun: (Map<String, String>) -> Unit): AdminForm {
    val message = listOfNotNull(
        op.signature,
        if (op.readOnly) stringResource(Res.string.gwa3_ops_reads_detail) else stringResource(Res.string.gwa3_ops_changes_detail),
        if (op.hostWide) stringResource(Res.string.gwa3_ops_host_wide) else null,
    ).joinToString("\n\n")
    val linesHint = stringResource(Res.string.gwa3_ops_hint_lines)
    val propsHint = stringResource(Res.string.gwa3_ops_hint_props)
    val fields = op.fields.map { field -> adminField(field, linesHint, propsHint) }
    return AdminForm(op.label, message, fields, if (op.readOnly) stringResource(Res.string.gwa3_run) else stringResource(Res.string.gwa3_ops_run_change), onRun)
}

private fun adminField(field: OpsField, linesHint: String, propsHint: String): AdminField {
    val unset = OpsViewModel.UNSET
    val options = when {
        field.options.isNotEmpty() -> (if (field.required) emptyList() else listOf(unset)) + field.options
        field.type == OpsInput.Boolean -> (if (field.required) emptyList() else listOf(unset)) + listOf("true", "false")
        else -> emptyList()
    }
    val multiline = field.type in setOf(OpsInput.Lines, OpsInput.Integers, OpsInput.Object, OpsInput.Array, OpsInput.Records, OpsInput.Properties, OpsInput.JsonValue, OpsInput.SecretObject, OpsInput.SecretProperties)
    val hint = when (field.type) {
        OpsInput.Lines, OpsInput.Integers -> linesHint
        OpsInput.Properties, OpsInput.SecretProperties -> propsHint
        OpsInput.Object, OpsInput.SecretObject -> "{ … }"
        OpsInput.Array, OpsInput.Records -> "[ … ]"
        OpsInput.Integer -> "0"
        OpsInput.Decimal -> "0.0"
        else -> null
    }
    return AdminField(
        key = field.key,
        label = "${field.label} (${field.key})",
        placeholder = hint,
        initial = field.initial.ifEmpty { if (options.isNotEmpty() && !field.required) unset else "" },
        password = field.sensitive && !multiline,
        required = field.required,
        multiline = multiline,
        options = options,
    )
}
