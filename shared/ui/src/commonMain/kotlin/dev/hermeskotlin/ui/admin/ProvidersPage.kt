package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.LogIn
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.AuxiliaryModels
import dev.hermeskotlin.core.admin.CredentialPool
import dev.hermeskotlin.core.admin.CustomEndpoints
import dev.hermeskotlin.core.admin.EndpointProbe
import dev.hermeskotlin.core.admin.OAuthProvider
import dev.hermeskotlin.core.admin.OAuthStart
import dev.hermeskotlin.core.admin.ProvidersApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.ActionRow
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** A model change the gateway held back until the user confirms a costly model. */
data class HeldModel(val provider: String, val model: String, val task: String?, val message: String)

/** An OAuth sign-in going on now: what to show the user, and its poll. */
data class OAuthSignIn(val provider: OAuthProvider, val start: OAuthStart)

data class ProvidersUiState(
    val endpoints: CustomEndpoints? = null,
    val auxiliary: AuxiliaryModels? = null,
    val pool: List<CredentialPool>? = null,
    val oauth: List<OAuthProvider>? = null,
    val loadError: AdminNotice? = null,
    val loading: Boolean = false,
    val probe: EndpointProbe? = null,
    val held: HeldModel? = null,
    val signIn: OAuthSignIn? = null,
)

/**
 * Where the profile's models come from: OpenAI-compatible endpoints (the LAN gateway, say), the default and
 * side-task models, pooled keys and OAuth sign-ins. Keys only go out; what comes back is the gateway's masked preview.
 */
class ProvidersViewModel(private val api: ProvidersApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(ProvidersUiState())
    val state: StateFlow<ProvidersUiState> = _state.asStateFlow()
    private var poller: Job? = null

    override fun reset() {
        poller?.cancel()
        _state.value = ProvidersUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.customEndpoints(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { endpoints ->
            _state.update { it.copy(endpoints = endpoints, loading = false) }
            readRest()
        }
    }

    /** The other sections, each on its own: one a gateway doesn't have leaves the others. */
    private fun readRest() {
        val url = gateway ?: return
        val p = profile
        viewModelScope.launch {
            (api.auxiliaryModels(url, p) as? ApiResult.Success)?.value?.let { v -> if (gateway == url) _state.update { it.copy(auxiliary = v) } }
            (api.credentialPool(url, p) as? ApiResult.Success)?.value?.let { v -> if (gateway == url) _state.update { it.copy(pool = v) } }
            (api.oauthProviders(url, p) as? ApiResult.Success)?.value?.let { v -> if (gateway == url) _state.update { it.copy(oauth = v) } }
        }
    }

    fun probe(name: String, baseUrl: String, model: String, apiKey: String?) =
        act("probe", { url, _ -> api.probeEndpoint(url, name, baseUrl, model, apiKey) }) { probe -> _state.update { it.copy(probe = probe) } }

    fun saveEndpoint(name: String, baseUrl: String, model: String, apiKey: String?, makeDefault: Boolean) =
        act("save-endpoint", { url, p -> api.saveEndpoint(url, p, name, baseUrl, model, apiKey, makeDefault) }) {
            notify(AdminNotice(res = Res.string.gwadmin_endpoint_saved, args = listOf(name)))
            refresh()
        }

    fun activate(id: String) = act("activate:$id", { url, p -> api.activateEndpoint(url, p, id) }) {
        notify(AdminNotice(res = Res.string.gwadmin_endpoint_activated, args = listOf(id)))
        refresh()
    }

    fun deleteEndpoint(id: String) = act("delete:$id", { url, p -> api.deleteEndpoint(url, p, id) }) {
        notify(AdminNotice(res = Res.string.gwadmin_endpoint_deleted, args = listOf(id)))
        refresh()
    }

    /** Sets the default model ([task] null) or a side task's; a costly one is held for [confirmHeld]. */
    fun setModel(provider: String, model: String, task: String?, confirmed: Boolean = false) =
        act("model", { url, p -> api.setModel(url, p, provider, model, task, confirmed) }) { result ->
            if (result.confirmRequired) {
                _state.update { it.copy(held = HeldModel(provider, model, task, result.confirmMessage.orEmpty())) }
            } else {
                _state.update { it.copy(held = null) }
                notify(AdminNotice(res = Res.string.gwadmin_model_saved, args = listOf(model)))
                refresh()
            }
        }

    fun confirmHeld() {
        val held = _state.value.held ?: return
        _state.update { it.copy(held = null) }
        setModel(held.provider, held.model, held.task, confirmed = true)
    }

    fun dropHeld() = _state.update { it.copy(held = null) }

    fun addPooledKey(provider: String, apiKey: String, label: String?) =
        act("pool-add", { url, p -> api.addPooledKey(url, p, provider, apiKey, label) }) {
            notify(AdminNotice(res = Res.string.gwadmin_pool_added, args = listOf(provider)))
            refresh()
        }

    fun removePooledKey(provider: String, index: Int) =
        act("pool-remove", { url, p -> api.removePooledKey(url, p, provider, index) }) {
            notify(AdminNotice(res = Res.string.gwadmin_pool_removed, args = listOf(provider)))
            refresh()
        }

    fun signIn(provider: OAuthProvider) = act("oauth:${provider.id}", { url, p -> api.startOAuth(url, p, provider.id) }) { start ->
        _state.update { it.copy(signIn = OAuthSignIn(provider, start)) }
        pollSignIn()
    }

    /** The code a PKCE sign-in's page showed, pasted back. */
    fun submitCode(code: String) {
        val signIn = _state.value.signIn ?: return
        act("oauth-code", { url, p -> api.submitOAuthCode(url, p, signIn.provider.id, signIn.start.sessionId, code) }) { }
    }

    fun cancelSignIn() {
        val signIn = _state.value.signIn ?: return
        poller?.cancel()
        _state.update { it.copy(signIn = null) }
        val url = gateway ?: return
        viewModelScope.launch { api.cancelOAuth(url, signIn.start.sessionId) }
    }

    fun signOut(provider: OAuthProvider) = act("signout:${provider.id}", { url, p -> api.disconnectOAuth(url, p, provider.id) }) {
        notify(AdminNotice(res = Res.string.gwadmin_oauth_signed_out, args = listOf(provider.name)))
        refresh()
    }

    private fun pollSignIn() {
        val url = gateway ?: return
        val p = profile
        poller?.cancel()
        poller = viewModelScope.launch {
            repeat(MAX_POLLS) {
                delay(POLL_MS)
                val signIn = _state.value.signIn ?: return@launch
                val read = api.pollOAuth(url, p, signIn.provider.id, signIn.start.sessionId)
                if (gateway != url) return@launch
                val poll = (read as? ApiResult.Success)?.value
                when {
                    read !is ApiResult.Success && read !is ApiResult.Unavailable -> {
                        _state.update { it.copy(signIn = null) }
                        failure(read)?.let(::notify)
                        return@launch
                    }
                    poll == null || poll.pending -> Unit
                    poll.approved -> {
                        _state.update { it.copy(signIn = null) }
                        notify(AdminNotice(res = Res.string.gwadmin_oauth_signed_in, args = listOf(signIn.provider.name)))
                        refresh()
                        return@launch
                    }
                    else -> {
                        _state.update { it.copy(signIn = null) }
                        notify(AdminNotice(raw = poll.errorMessage ?: poll.status, error = true))
                        return@launch
                    }
                }
            }
            _state.update { it.copy(signIn = null) }
            notify(AdminNotice(res = Res.string.gwadmin_oauth_timed_out, error = true))
        }
    }

    companion object {
        private const val POLL_MS = 2_000L
        private const val MAX_POLLS = 300
    }
}

@Composable
internal fun ProvidersPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: ProvidersViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    val uri = LocalUriHandler.current
    val w = ProviderWords.current()
    AdminScaffold(stringResource(Res.string.gwadmin_providers), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val endpoints = state.endpoints
        val error = state.loadError
        if (endpoints == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        state.signIn?.let { signIn -> SignInSection(signIn, busy, onOpen = { runCatching { uri.openUri(it) } }, onCode = { forms.open(w.codeForm(model::submitCode)) }, onCancel = model::cancelSignIn) }
        state.held?.let { held ->
            Section(stringResource(Res.string.gwadmin_model_confirm_title)) {
                AdminValueRow(held.model, held.message)
                AdminButtons {
                    Button(stringResource(Res.string.common_cancel), onClick = model::dropHeld, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                    Button(stringResource(Res.string.gwadmin_model_confirm), onClick = model::confirmHeld, size = ButtonSize.Small)
                }
            }
        }
        Section(stringResource(Res.string.gwadmin_default_model)) {
            val current = endpoints.current
            AdminValueRow(stringResource(Res.string.gwadmin_default_model), listOf(current.provider, current.model).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "?" })
            Divider()
            ActionRow(stringResource(Res.string.gwadmin_model_change), Lucide.Pencil) {
                forms.open(w.modelForm(null, current.provider, current.model) { provider, m -> model.setModel(provider, m, null) })
            }
        }
        Section(stringResource(Res.string.gwadmin_endpoints)) {
            AdminHint(stringResource(Res.string.gwadmin_endpoints_intro))
            ActionRow(stringResource(Res.string.gwadmin_endpoint_add), Lucide.Plus) {
                forms.open(w.endpointForm { name, base, m, key, makeDefault -> model.saveEndpoint(name, base, m, key, makeDefault) })
            }
            ActionRow(stringResource(Res.string.gwadmin_endpoint_probe), Lucide.Check) {
                forms.open(w.probeForm { name, base, m, key -> model.probe(name, base, m, key) })
            }
            state.probe?.let { probe ->
                Divider()
                AdminValueRow(
                    stringResource(if (probe.ok) Res.string.gwadmin_probe_ok else Res.string.gwadmin_probe_failed),
                    listOfNotNull(probe.message, probe.models.take(12).joinToString(", ").takeIf { it.isNotBlank() }).joinToString("\n"),
                    valueColor = if (probe.ok) Theme[colors][success] else null,
                )
            }
            for (endpoint in endpoints.endpoints) {
                Divider()
                AdminItemRow(
                    title = endpoint.name.ifBlank { endpoint.id },
                    detail = listOf(endpoint.baseUrl, endpoint.model).filter { it.isNotBlank() }.joinToString(" · "),
                    icon = Lucide.Server,
                    extra = listOfNotNull(
                        stringResource(Res.string.gwadmin_endpoint_current).takeIf { endpoint.isCurrent },
                        endpoint.apiKeyPreview?.takeIf { endpoint.hasApiKey && it.isNotBlank() },
                    ).joinToString(" · "),
                    extraColor = if (endpoint.isCurrent) Theme[colors][success] else null,
                ) {
                    if (!endpoint.isCurrent) {
                        val use = stringResource(Res.string.gwadmin_endpoint_use)
                        val ask = AdminAsk(use, stringResource(Res.string.gwadmin_endpoint_use_detail, endpoint.name.ifBlank { endpoint.id }), use) { model.activate(endpoint.id) }
                        IconButton(Lucide.Check, contentDescription = stringResource(Res.string.gwadmin_endpoint_use_named, endpoint.name.ifBlank { endpoint.id }), onClick = { confirm.ask(ask) }, enabled = busy == null)
                    }
                    val remove = stringResource(Res.string.gwadmin_endpoint_delete)
                    val ask = AdminAsk(remove, stringResource(Res.string.gwadmin_endpoint_delete_detail, endpoint.name.ifBlank { endpoint.id }), stringResource(Res.string.common_remove), destructive = true) { model.deleteEndpoint(endpoint.id) }
                    IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.gwadmin_endpoint_delete_named, endpoint.name.ifBlank { endpoint.id }), onClick = { confirm.ask(ask) }, enabled = busy == null)
                }
            }
        }
        state.auxiliary?.takeIf { it.tasks.isNotEmpty() }?.let { aux ->
            Section(stringResource(Res.string.gwadmin_aux_models)) {
                AdminHint(stringResource(Res.string.gwadmin_aux_intro))
                aux.tasks.forEachIndexed { i, task ->
                    if (i > 0) Divider()
                    AdminItemRow(
                        title = task.label ?: task.task,
                        detail = listOf(task.provider, task.model).filter { it.isNotBlank() }.joinToString(" · "),
                        icon = Lucide.Cpu,
                        extra = task.hint,
                    ) {
                        IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.gwadmin_aux_change, task.label ?: task.task), enabled = busy == null, onClick = {
                            forms.open(w.modelForm(task.label ?: task.task, task.provider, task.model) { provider, m -> model.setModel(provider, m, task.task) })
                        })
                    }
                }
            }
        }
        // Mixture-of-agents presets and per-model capabilities (ModelsAdminSections.kt).
        ModelsAdminSections(gateway, profile, endpoints.current.provider, endpoints.current.model)
        state.pool?.let { pools ->
            Section(stringResource(Res.string.gwadmin_pool)) {
                AdminHint(stringResource(Res.string.gwadmin_pool_intro))
                ActionRow(stringResource(Res.string.gwadmin_pool_add), Lucide.Plus) {
                    forms.open(w.poolForm { provider, key, label -> model.addPooledKey(provider, key, label) })
                }
                for (pool in pools) for (entry in pool.entries) {
                    Divider()
                    AdminItemRow(
                        title = "${pool.provider} · ${entry.label}",
                        detail = listOf(entry.tokenPreview, entry.source, entry.lastStatus.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                        icon = Lucide.KeyRound,
                    ) {
                        val remove = stringResource(Res.string.gwadmin_pool_remove)
                        val ask = AdminAsk(remove, stringResource(Res.string.gwadmin_pool_remove_detail, entry.label, pool.provider), stringResource(Res.string.common_remove), destructive = true) {
                            model.removePooledKey(pool.provider, entry.index)
                        }
                        IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.gwadmin_pool_remove_named, entry.label), onClick = { confirm.ask(ask) }, enabled = busy == null)
                    }
                }
            }
        }
        state.oauth?.takeIf { it.isNotEmpty() }?.let { providers ->
            Section(stringResource(Res.string.gwadmin_oauth)) {
                providers.forEachIndexed { i, provider ->
                    if (i > 0) Divider()
                    AdminItemRow(
                        title = provider.name.ifBlank { provider.id },
                        detail = when {
                            provider.signedIn -> stringResource(Res.string.gwadmin_oauth_signed_in_state)
                            !provider.canSignInHere -> provider.cliCommand?.let { stringResource(Res.string.gwadmin_oauth_cli, it) } ?: stringResource(Res.string.gwadmin_oauth_not_here)
                            else -> stringResource(Res.string.gwadmin_oauth_signed_out_state)
                        },
                        icon = Lucide.LogIn,
                        extraColor = Theme[colors][success],
                    ) {
                        if (provider.canSignInHere && !provider.signedIn) {
                            IconButton(Lucide.LogIn, contentDescription = stringResource(Res.string.gwadmin_oauth_sign_in, provider.name), onClick = { model.signIn(provider) }, enabled = busy == null && state.signIn == null)
                        }
                        if (provider.signedIn && provider.disconnectable) {
                            val out = stringResource(Res.string.gwadmin_oauth_sign_out)
                            val ask = AdminAsk(out, stringResource(Res.string.gwadmin_oauth_sign_out_detail, provider.name), out, destructive = true) { model.signOut(provider) }
                            IconButton(Lucide.LogOut, contentDescription = stringResource(Res.string.gwadmin_oauth_sign_out_named, provider.name), onClick = { confirm.ask(ask) }, enabled = busy == null)
                        }
                    }
                }
            }
        }
    }
    AdminFormDialog(forms.form, forms::dismiss)
    AdminConfirmDialog(confirm)
}

@Composable
private fun SignInSection(signIn: OAuthSignIn, busy: String?, onOpen: (String) -> Unit, onCode: () -> Unit, onCancel: () -> Unit) {
    Section(stringResource(Res.string.gwadmin_oauth_signing_in, signIn.provider.name)) {
        signIn.start.userCode?.let { AdminValueRow(stringResource(Res.string.gwadmin_oauth_code), it, mono = true) }
        AdminHint(stringResource(if (signIn.start.flow == "pkce") Res.string.gwadmin_oauth_pkce_hint else Res.string.gwadmin_oauth_device_hint))
        AdminButtons {
            val page = signIn.start.verificationUrl ?: signIn.start.authUrl
            if (page != null) Button(stringResource(Res.string.gwadmin_oauth_open), onClick = { onOpen(page) }, size = ButtonSize.Small, leadingIcon = Lucide.ExternalLink)
            if (signIn.start.flow == "pkce") Button(stringResource(Res.string.gwadmin_oauth_paste), onClick = onCode, size = ButtonSize.Small, variant = ButtonVariant.Secondary, enabled = busy == null)
            Button(stringResource(Res.string.common_cancel), onClick = onCancel, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.X)
        }
    }
}

/** The words the page's forms need, read once per composition so the forms can be built outside it. */
private class ProviderWords(
    val provider: String, val model: String, val modelTitle: String, val modelDetail: String, val save: String,
    val endpointTitle: String, val endpointDetail: String, val name: String, val baseUrl: String, val apiKey: String,
    val apiKeyHint: String, val makeDefault: String, val yes: String, val no: String, val probe: String, val probeDetail: String,
    val poolTitle: String, val poolDetail: String, val label: String, val codeTitle: String, val codeDetail: String, val code: String,
    val send: String, val auxTitle: String,
) {
    fun modelForm(task: String?, provider: String, model: String, onSave: (String, String) -> Unit) = AdminForm(
        title = task?.let { auxTitle.replace("%1\$s", it) } ?: modelTitle,
        message = modelDetail,
        fields = listOf(AdminField("provider", this.provider, initial = provider), AdminField("model", this.model, initial = model)),
        confirm = save,
    ) { onSave(it["provider"].orEmpty(), it["model"].orEmpty()) }

    fun endpointForm(onSave: (String, String, String, String?, Boolean) -> Unit) = AdminForm(
        title = endpointTitle,
        message = endpointDetail,
        fields = listOf(
            AdminField("name", name, placeholder = "lan-gateway"),
            AdminField("base", baseUrl, placeholder = "https://host:port/v1"),
            AdminField("model", model),
            AdminField("key", apiKey, password = true, required = false, supporting = apiKeyHint),
            AdminField("default", makeDefault, options = listOf(no, yes)),
        ),
        confirm = save,
    ) { onSave(it["name"].orEmpty(), it["base"].orEmpty(), it["model"].orEmpty(), it["key"]?.takeIf { k -> k.isNotBlank() }, it["default"] == yes) }

    fun probeForm(onProbe: (String, String, String, String?) -> Unit) = AdminForm(
        title = probe,
        message = probeDetail,
        fields = listOf(
            AdminField("base", baseUrl, placeholder = "https://host:port/v1"),
            AdminField("model", model, required = false),
            AdminField("key", apiKey, password = true, required = false),
        ),
        confirm = probe,
    ) { onProbe("probe", it["base"].orEmpty(), it["model"].orEmpty(), it["key"]?.takeIf { k -> k.isNotBlank() }) }

    fun poolForm(onAdd: (String, String, String?) -> Unit) = AdminForm(
        title = poolTitle,
        message = poolDetail,
        fields = listOf(AdminField("provider", provider, placeholder = "openrouter"), AdminField("key", apiKey, password = true), AdminField("label", label, required = false)),
        confirm = save,
    ) { onAdd(it["provider"].orEmpty().lowercase(), it["key"].orEmpty(), it["label"]) }

    fun codeForm(onSend: (String) -> Unit) = AdminForm(codeTitle, codeDetail, listOf(AdminField("code", code, password = true)), send) { onSend(it["code"].orEmpty()) }

    companion object {
        @Composable
        fun current() = ProviderWords(
            provider = stringResource(Res.string.gwadmin_field_provider),
            model = stringResource(Res.string.gwadmin_field_model),
            modelTitle = stringResource(Res.string.gwadmin_model_change),
            modelDetail = stringResource(Res.string.gwadmin_model_change_detail),
            save = stringResource(Res.string.app_save),
            endpointTitle = stringResource(Res.string.gwadmin_endpoint_add),
            endpointDetail = stringResource(Res.string.gwadmin_endpoint_add_detail),
            name = stringResource(Res.string.gwadmin_field_name),
            baseUrl = stringResource(Res.string.gwadmin_field_base_url),
            apiKey = stringResource(Res.string.gwadmin_field_api_key),
            apiKeyHint = stringResource(Res.string.gwadmin_field_api_key_hint),
            makeDefault = stringResource(Res.string.gwadmin_field_make_default),
            yes = stringResource(Res.string.gwadmin_yes),
            no = stringResource(Res.string.gwadmin_no),
            probe = stringResource(Res.string.gwadmin_endpoint_probe),
            probeDetail = stringResource(Res.string.gwadmin_endpoint_probe_detail),
            poolTitle = stringResource(Res.string.gwadmin_pool_add),
            poolDetail = stringResource(Res.string.gwadmin_pool_add_detail),
            label = stringResource(Res.string.gwadmin_field_label),
            codeTitle = stringResource(Res.string.gwadmin_oauth_paste),
            codeDetail = stringResource(Res.string.gwadmin_oauth_paste_detail),
            code = stringResource(Res.string.gwadmin_oauth_code),
            send = stringResource(Res.string.gwadmin_send),
            auxTitle = stringResource(Res.string.gwadmin_aux_change),
        )
    }
}
