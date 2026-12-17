package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Save
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.PluginSettingField
import dev.hermeskotlin.core.admin.PluginSettingProblem
import dev.hermeskotlin.core.admin.PluginSettingValues
import dev.hermeskotlin.core.admin.PluginSettingsApi
import dev.hermeskotlin.core.admin.PluginSettingsEntry
import dev.hermeskotlin.core.admin.PluginSettingsSave
import dev.hermeskotlin.core.admin.ProvidersApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

data class PluginSettingsUiState(
    /** The installed plugins that declare settings; null until read. */
    val entries: List<PluginSettingsEntry>? = null,
    val loadError: AdminNotice? = null,
    val loading: Boolean = false,
    /** Why fields can't be saved, by field key, from the last Save. */
    val problems: Map<String, PluginSettingProblem> = emptyMap(),
    /** Counts saves that went through, so the form starts again from what the gateway now holds. */
    val saves: Int = 0,
)

/** What a save did: [written] settings and [stored] secrets; [stoppedAt] is why it stopped part way, if it did. */
private data class PluginSettingsWritten(val written: List<String>, val stored: List<String>, val stoppedAt: String? = null)

/**
 * Settings forms for the installed plugins (ported from Conduit's plugin settings, against the stock gateway's
 * `plugins.manage` `list`/`settings`): each plugin whose manifest declares a `config_schema` gets its fields;
 * a save sends only what changed, secrets first to the profile's `.env`, then the rest to `config.yaml`.
 */
class PluginSettingsViewModel(
    private val api: PluginSettingsApi,
    private val providers: ProvidersApi,
    diagnostics: DiagnosticsLog?,
) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(PluginSettingsUiState())
    val state: StateFlow<PluginSettingsUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = PluginSettingsUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> rpc { api.list(url, p) } }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { entries ->
            _state.update { it.copy(entries = entries, loading = false) }
        }
    }

    /** The plugin [key]'s form, when it has one. */
    fun entry(key: String): PluginSettingsEntry? = _state.value.entries?.firstOrNull { it.key == key || it.name == key }

    /** Whether the plugin named [name] (or keyed so) has a settings form. */
    fun hasSettings(name: String): Boolean = entry(name) != null

    /** Checks [texts] (by field key) for [entry]: the plan to save, or null when a field is wrong (said by field) or nothing changed. */
    fun plan(entry: PluginSettingsEntry, texts: Map<String, String>): PluginSettingsSave? {
        val plan = PluginSettingsSave.of(entry.fields, texts)
        _state.update { it.copy(problems = plan.problems) }
        if (plan.problems.isNotEmpty()) return null
        if (plan.empty) {
            notify(AdminNotice(res = Res.string.af2_plugin_settings_nothing))
            return null
        }
        return plan
    }

    fun save(entry: PluginSettingsEntry, plan: PluginSettingsSave) = act("settings:${entry.key}", { url, p -> write(url, p, entry, plan) }) { done ->
        notify(
            if (done.stoppedAt != null) {
                AdminNotice(res = Res.string.af2_plugin_settings_partial, args = listOf(done.stored.joinToString(", ")), error = true)
            } else {
                AdminNotice(res = Res.string.af2_plugin_settings_saved)
            },
        )
        _state.update { it.copy(saves = it.saves + 1) }
        refresh()
    }

    /**
     * Secrets first, one `PUT /api/env` each, then the plain settings in one call. A failure before anything was
     * stored is the failure; one after says which keys did land, rather than suggest nothing changed.
     */
    private suspend fun write(url: GatewayUrl, profile: String?, entry: PluginSettingsEntry, plan: PluginSettingsSave): ApiResult<PluginSettingsWritten> {
        val stored = mutableListOf<String>()
        for ((env, value) in plan.secrets) {
            when (val result = providers.setEnvKey(url, profile, env, value)) {
                is ApiResult.Success -> stored += env
                else -> return if (stored.isEmpty()) result.mapFailure() else ApiResult.Success(PluginSettingsWritten(emptyList(), stored, result.errorMessage))
            }
        }
        if (plan.values.isEmpty()) return ApiResult.Success(PluginSettingsWritten(emptyList(), stored))
        return when (val result = rpc { api.save(url, profile, entry.key, plan.values) }) {
            is ApiResult.Success -> ApiResult.Success(PluginSettingsWritten(result.value, stored))
            else -> if (stored.isEmpty()) result.mapFailure() else ApiResult.Success(PluginSettingsWritten(emptyList(), stored, result.errorMessage))
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> ApiResult<*>.mapFailure(): ApiResult<T> = this as ApiResult<T>
}

/** A field's problem in words. */
private fun PluginSettingProblem.words(): StringResource = when (this) {
    PluginSettingProblem.NotANumber -> Res.string.af2_plugin_setting_not_number
    PluginSettingProblem.NotJson -> Res.string.af2_plugin_setting_not_json
    PluginSettingProblem.NotAChoice -> Res.string.af2_plugin_setting_not_choice
    PluginSettingProblem.Required -> Res.string.af2_plugin_setting_required
}

/**
 * One plugin's settings form: a field per declared setting (text, number, switch, choice, JSON, secret), and
 * Save, which asks first since it writes the profile's config on the gateway.
 */
@Composable
internal fun PluginSettingsPage(model: PluginSettingsViewModel, pluginKey: String, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val entry = state.entries?.firstOrNull { it.key == pluginKey || it.name == pluginKey }
    AdminScaffold(
        stringResource(Res.string.af2_plugin_settings_named, entry?.name ?: pluginKey),
        onBack,
        loading = state.loading,
        onRefresh = model::refresh,
    ) {
        if (entry == null) {
            val error = state.loadError
            when {
                error != null -> AdminLoadError(error, model::refresh)
                state.entries == null -> AdminLoading()
                else -> AdminHint(stringResource(Res.string.af2_plugin_settings_none))
            }
            return@AdminScaffold
        }
        AdminHint(stringResource(Res.string.af2_plugin_settings_intro))
        AdminNoticeLine(notice)
        // Text per field, from what the gateway holds; again after each save.
        val texts = remember(entry, state.saves) { mutableStateMapOf<String, String>() }
        val fields = remember(entry, state.saves) { entry.fields.associate { it.key to TextFieldState(PluginSettingValues.initialText(it)) } }
        LaunchedEffect(entry, state.saves) { entry.fields.forEach { texts[it.key] = PluginSettingValues.initialText(it) } }
        Section(entry.name) {
            entry.fields.forEachIndexed { i, field ->
                if (i > 0) Divider()
                PluginSettingRow(
                    field,
                    text = texts[field.key] ?: PluginSettingValues.initialText(field),
                    textState = fields.getValue(field.key),
                    onText = { texts[field.key] = it },
                    problem = state.problems[field.key],
                    enabled = busy == null,
                )
            }
        }
        AdminButtons {
            val save = stringResource(Res.string.af2_plugin_settings_save)
            val detail = stringResource(Res.string.af2_plugin_settings_save_detail, entry.name)
            Button(
                save,
                onClick = {
                    val typed = entry.fields.associate { field ->
                        field.key to if (field.type == "boolean" || field.type == "enum") texts[field.key].orEmpty() else fields.getValue(field.key).text.toString()
                    }
                    model.plan(entry, typed)?.let { plan -> confirm.ask(AdminAsk(save, detail, save) { model.save(entry, plan) }) }
                },
                size = ButtonSize.Small,
                leadingIcon = Lucide.Save,
                enabled = busy == null,
                loading = busy == "settings:${entry.key}",
            )
        }
    }
    AdminConfirmDialog(confirm)
}

@Composable
private fun PluginSettingRow(
    field: PluginSettingField,
    text: String,
    textState: TextFieldState,
    onText: (String) -> Unit,
    problem: PluginSettingProblem?,
    enabled: Boolean,
) {
    val detail = field.description.takeIf { it.isNotBlank() }
    when (field.type) {
        "boolean" -> SwitchRow(field.label, detail, text.equals("true", ignoreCase = true), { onText(it.toString()) }, enabled = enabled)
        "enum" -> Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(field.label, style = Theme[typography][body], color = Theme[colors][dev.hermeskotlin.designsystem.text])
            detail?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
            SegmentedControl(
                options = field.choices,
                selected = text,
                onSelect = onText,
                optionLabel = { it },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
            )
            problem?.let { Text(stringResource(it.words()), style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
        }
        else -> Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            val secretNote = if (field.secret) {
                stringResource(if (field.hasValue) Res.string.af2_plugin_secret_set else Res.string.af2_plugin_secret_unset)
            } else {
                null
            }
            TextField(
                state = textState,
                label = field.label,
                placeholder = field.env.takeIf { field.secret },
                supportingText = listOfNotNull(detail, secretNote).joinToString("\n").ifEmpty { null },
                error = problem?.let { stringResource(it.words()) },
                enabled = enabled,
                singleLine = field.type != "json",
                maxLines = if (field.type == "json") 10 else 1,
                password = field.secret,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = if (field.type == "number") KeyboardType.Decimal else KeyboardType.Text,
                ),
            )
        }
    }
}
