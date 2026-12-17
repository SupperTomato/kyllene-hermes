package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Trash2
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.EnvKey
import dev.hermeskotlin.core.admin.ProvidersApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.ActionRow
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class KeysUiState(val keys: List<EnvKey>? = null, val loadError: AdminNotice? = null, val loading: Boolean = false)

/** The profile's `.env` keys: listed masked as the gateway previews them, only ever written or removed from here. */
class KeysViewModel(private val api: ProvidersApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(KeysUiState())
    val state: StateFlow<KeysUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = KeysUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.envKeys(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { keys ->
            _state.update { it.copy(keys = keys, loading = false) }
        }
    }

    fun set(key: String, value: String) = act("set:$key", { url, p -> api.setEnvKey(url, p, key, value) }) {
        notify(AdminNotice(res = Res.string.gwadmin_key_saved, args = listOf(key)))
        refresh()
    }

    fun delete(key: String) = act("delete:$key", { url, p -> api.deleteEnvKey(url, p, key) }) {
        notify(AdminNotice(res = Res.string.gwadmin_key_removed, args = listOf(key)))
        refresh()
    }
}

@Composable
internal fun KeysPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: KeysViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    var showAll by rememberSaveable { mutableStateOf(false) }
    val forms = rememberAdminForm()
    val nameLabel = stringResource(Res.string.gwadmin_key_name)
    val valueLabel = stringResource(Res.string.gwadmin_key_value)
    val editDetail = stringResource(Res.string.gwadmin_key_edit_detail)
    val addTitle = stringResource(Res.string.gwadmin_key_add)
    val save = stringResource(Res.string.app_save)
    // Writes one key: a new one's name too; the value is typed hidden and never shown again.
    fun edit(existing: String?) = forms.open(
        AdminForm(
            title = existing ?: addTitle,
            message = editDetail,
            fields = listOfNotNull(
                AdminField("name", nameLabel, placeholder = "MY_API_KEY").takeIf { existing == null },
                AdminField("value", valueLabel, password = true),
            ),
            confirm = save,
        ) { values ->
            val name = existing ?: values["name"].orEmpty()
            if (ProvidersApi.validKeyName(name)) model.set(name, values["value"].orEmpty())
        },
    )
    val filter = rememberTextFieldState()
    AdminScaffold(stringResource(Res.string.gwadmin_keys), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val keys = state.keys
        val error = state.loadError
        if (keys == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminHint(stringResource(Res.string.gwadmin_keys_intro))
        AdminNoticeLine(notice)
        TextField(state = filter, placeholder = stringResource(Res.string.gwadmin_keys_filter), leadingIcon = Lucide.Search, clearable = true)
        Section(stringResource(Res.string.gwadmin_keys)) {
            ActionRow(stringResource(Res.string.gwadmin_key_add), Lucide.Plus) { edit(null) }
            Divider()
            SwitchRow(stringResource(Res.string.gwadmin_keys_show_all), null, showAll, { showAll = it })
            val query = filter.text.toString().trim()
            val shown = keys.filter { !it.channelManaged && (showAll || it.isSet) }
                .filter { query.isEmpty() || it.name.contains(query, ignoreCase = true) || it.providerLabel.contains(query, ignoreCase = true) || it.description.contains(query, ignoreCase = true) }
            if (shown.isEmpty()) {
                Divider()
                AdminHint(stringResource(Res.string.gwadmin_keys_none))
            }
            for (key in shown) {
                Divider()
                AdminItemRow(
                    title = key.name,
                    detail = listOf(key.providerLabel, key.description).firstOrNull { it.isNotBlank() },
                    icon = Lucide.KeyRound,
                    extra = if (key.isSet) key.redactedValue?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.gwadmin_key_set) else stringResource(Res.string.gwadmin_key_unset),
                    extraColor = if (key.isSet) Theme[colors][success] else null,
                ) {
                    IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.gwadmin_key_edit, key.name), onClick = { edit(key.name) }, enabled = busy == null)
                    if (key.isSet) {
                        val remove = stringResource(Res.string.gwadmin_key_remove)
                        val ask = AdminAsk(remove, stringResource(Res.string.gwadmin_key_remove_detail, key.name), stringResource(Res.string.common_remove), destructive = true) { model.delete(key.name) }
                        IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.gwadmin_key_remove_named, key.name), onClick = { confirm.ask(ask) }, enabled = busy == null)
                    }
                }
            }
        }
    }
    AdminFormDialog(forms.form, forms::dismiss)
    AdminConfirmDialog(confirm)
}
