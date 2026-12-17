package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.UserCheck
import com.composables.icons.lucide.UserX
import com.composables.icons.lucide.X
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.MessagingAdminApi
import dev.hermeskotlin.core.admin.MessagingPlatform
import dev.hermeskotlin.core.admin.Pairing
import dev.hermeskotlin.core.admin.TelegramSetup
import dev.hermeskotlin.core.admin.TelegramSetupStatus
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.ActionRow
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** A Telegram bot being made: the setup service's link, then the bot once it exists. */
data class TelegramFlow(val setup: TelegramSetup, val status: TelegramSetupStatus? = null) {
    val ready: Boolean get() = status?.status == "ready"
}

data class MessagingUiState(
    val platforms: List<MessagingPlatform>? = null,
    val pairing: Pairing? = null,
    val loadError: AdminNotice? = null,
    val loading: Boolean = false,
    val telegram: TelegramFlow? = null,
)

/** Messaging platforms, their keys (written only), tests, a Telegram bot made from the phone, and who may talk to the bots. */
class MessagingViewModel(private val api: MessagingAdminApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(MessagingUiState())
    val state: StateFlow<MessagingUiState> = _state.asStateFlow()
    private var poller: Job? = null

    override fun reset() {
        poller?.cancel()
        _state.value = MessagingUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.platforms(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { platforms ->
            _state.update { it.copy(platforms = platforms, loading = false) }
            val url = gateway ?: return@load
            val p = profile
            viewModelScope.launch {
                (api.pairing(url, p) as? ApiResult.Success)?.value?.let { pairing -> if (gateway == url) _state.update { it.copy(pairing = pairing) } }
            }
        }
    }

    fun setEnabled(platform: MessagingPlatform, on: Boolean) = act("enable:${platform.id}", { url, p -> api.updatePlatform(url, p, platform.id, enabled = on) }) {
        notify(AdminNotice(res = if (on) Res.string.gwadmin_platform_on else Res.string.gwadmin_platform_off, args = listOf(platform.name)))
        refresh()
    }

    fun saveKeys(platform: MessagingPlatform, values: Map<String, String>) =
        act("keys:${platform.id}", { url, p -> api.updatePlatform(url, p, platform.id, env = values.filterValues { it.isNotBlank() }) }) {
            notify(AdminNotice(res = Res.string.gwadmin_platform_saved, args = listOf(platform.name)))
            refresh()
        }

    fun test(platform: MessagingPlatform) = act("test:${platform.id}", { url, p -> api.testPlatform(url, p, platform.id) }) { result ->
        notify(AdminNotice(raw = result.message, error = !result.ok))
    }

    fun approve(platform: String, requestId: String? = null, code: String? = null) =
        act("approve", { url, p -> api.approve(url, p, platform, requestId, code) }) {
            notify(AdminNotice(res = Res.string.gwadmin_pairing_approved))
            refresh()
        }

    fun revoke(platform: String, userId: String) = act("revoke:$userId", { url, p -> api.revoke(url, p, platform, userId) }) {
        notify(AdminNotice(res = Res.string.gwadmin_pairing_revoked))
        refresh()
    }

    fun clearPending() = act("clear", { url, p -> api.clearPending(url, p) }) {
        notify(AdminNotice(res = Res.string.gwadmin_pairing_cleared))
        refresh()
    }

    fun startTelegram(botName: String?) = act("telegram", { url, _ -> api.startTelegram(url, botName) }) { setup ->
        _state.update { it.copy(telegram = TelegramFlow(setup)) }
        pollTelegram()
    }

    fun applyTelegram(allowedIds: List<String>) {
        val flow = _state.value.telegram ?: return
        act("telegram-apply", { url, p -> api.applyTelegram(url, p, flow.setup.pairingId, allowedIds) }) {
            _state.update { it.copy(telegram = null) }
            notify(AdminNotice(res = Res.string.gwadmin_telegram_done, args = listOf(flow.status?.botUsername.orEmpty())))
            refresh()
        }
    }

    fun cancelTelegram() {
        val flow = _state.value.telegram ?: return
        poller?.cancel()
        _state.update { it.copy(telegram = null) }
        val url = gateway ?: return
        viewModelScope.launch { api.cancelTelegram(url, flow.setup.pairingId) }
    }

    private fun pollTelegram() {
        val url = gateway ?: return
        poller?.cancel()
        poller = viewModelScope.launch {
            repeat(MAX_POLLS) {
                delay(POLL_MS)
                val flow = _state.value.telegram ?: return@launch
                when (val read = api.telegramStatus(url, flow.setup.pairingId)) {
                    is ApiResult.Success -> {
                        if (gateway != url) return@launch
                        _state.update { it.copy(telegram = flow.copy(status = read.value)) }
                        if (read.value.status == "ready") return@launch
                    }
                    is ApiResult.Unavailable -> Unit
                    else -> {
                        _state.update { it.copy(telegram = null) }
                        failure(read)?.let(::notify)
                        return@launch
                    }
                }
            }
            cancelTelegram()
            notify(AdminNotice(res = Res.string.gwadmin_oauth_timed_out, error = true))
        }
    }

    companion object {
        private const val POLL_MS = 3_000L
        private const val MAX_POLLS = 200
    }
}

@Composable
internal fun MessagingPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: MessagingViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    val uri = LocalUriHandler.current
    val save = stringResource(Res.string.app_save)
    val keyKeep = stringResource(Res.string.gwadmin_memory_secret_keep)
    val keysDetail = stringResource(Res.string.gwadmin_platform_keys_detail)
    val telegramTitle = stringResource(Res.string.gwadmin_telegram_new)
    val telegramDetail = stringResource(Res.string.gwadmin_telegram_new_detail)
    val botName = stringResource(Res.string.gwadmin_telegram_bot_name)
    val start = stringResource(Res.string.gwadmin_telegram_start)
    val allowTitle = stringResource(Res.string.gwadmin_telegram_allow)
    val allowDetail = stringResource(Res.string.gwadmin_telegram_allow_detail)
    val allowIds = stringResource(Res.string.gwadmin_telegram_ids)
    val codeTitle = stringResource(Res.string.gwadmin_pairing_code)
    val codeDetail = stringResource(Res.string.gwadmin_pairing_code_detail)
    val platformField = stringResource(Res.string.gwadmin_pairing_platform)
    val codeField = stringResource(Res.string.gwadmin_oauth_code)
    val approveWord = stringResource(Res.string.gwadmin_pairing_approve)
    AdminScaffold(stringResource(Res.string.gwadmin_messaging), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val platforms = state.platforms
        val error = state.loadError
        if (platforms == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        state.telegram?.let { flow ->
            Section(telegramTitle) {
                AdminHint(stringResource(if (flow.ready) Res.string.gwadmin_telegram_ready else Res.string.gwadmin_telegram_waiting, flow.status?.botUsername ?: flow.setup.suggestedUsername))
                AdminButtons {
                    if (!flow.ready) Button(stringResource(Res.string.gwadmin_telegram_open), onClick = { runCatching { uri.openUri(flow.setup.deepLink) } }, size = ButtonSize.Small, leadingIcon = Lucide.ExternalLink)
                    if (flow.ready) {
                        Button(allowTitle, size = ButtonSize.Small, leadingIcon = Lucide.Check, enabled = busy == null, onClick = {
                            forms.open(AdminForm(allowTitle, allowDetail, listOf(AdminField("ids", allowIds, initial = flow.status?.ownerUserId.orEmpty(), placeholder = "123456789")), save) { v ->
                                model.applyTelegram(v["ids"].orEmpty().split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() })
                            })
                        })
                    }
                    Button(stringResource(Res.string.common_cancel), onClick = model::cancelTelegram, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.X)
                }
            }
        }
        Section(stringResource(Res.string.gwadmin_platforms)) {
            if (state.telegram == null) {
                ActionRow(telegramTitle, Lucide.Send) {
                    forms.open(AdminForm(telegramTitle, telegramDetail, listOf(AdminField("name", botName, placeholder = "Hermes", required = false)), start) { v -> model.startTelegram(v["name"]) })
                }
            }
            for (platform in platforms) {
                Divider()
                val stateColor = when {
                    platform.state == "connected" -> Theme[colors][success]
                    platform.errorMessage != null -> Theme[colors][danger]
                    else -> null
                }
                AdminItemRow(
                    title = platform.name.ifBlank { platform.id },
                    detail = platform.errorMessage ?: platform.description,
                    icon = Lucide.MessageCircle,
                    extra = listOfNotNull(
                        platform.state.replace('_', ' ').takeIf { it.isNotBlank() },
                        stringResource(Res.string.gwadmin_platform_needs_keys).takeIf { !platform.configured },
                    ).joinToString(" · "),
                    extraColor = stateColor,
                ) {
                    if (platform.envVars.isNotEmpty()) {
                        IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.gwadmin_platform_keys, platform.name), enabled = busy == null, onClick = {
                            forms.open(
                                AdminForm(
                                    title = platform.name,
                                    message = keysDetail,
                                    fields = platform.envVars.map { key ->
                                        AdminField(key.key, key.key, password = true, required = key.required && !key.isSet, supporting = listOfNotNull(key.description, key.redactedValue?.let { "$it · $keyKeep" }.takeIf { key.isSet }).joinToString(" "))
                                    },
                                    confirm = save,
                                ) { v -> model.saveKeys(platform, v) },
                            )
                        })
                    }
                    if (platform.enabled) IconButton(Lucide.ShieldCheck, contentDescription = stringResource(Res.string.gwadmin_platform_test, platform.name), onClick = { model.test(platform) }, enabled = busy == null)
                }
                val on = stringResource(Res.string.gwadmin_platform_enable, platform.name)
                val enableDetail = stringResource(Res.string.gwadmin_platform_enable_detail, platform.name)
                val disableDetail = stringResource(Res.string.gwadmin_platform_disable_detail, platform.name)
                val turnOn = stringResource(Res.string.common_turn_on)
                val turnOff = stringResource(Res.string.gwadmin_turn_off)
                SwitchRow(on, null, platform.enabled, { checked ->
                    confirm.ask(AdminAsk(on, if (checked) enableDetail else disableDetail, if (checked) turnOn else turnOff, destructive = !checked) { model.setEnabled(platform, checked) })
                }, enabled = busy == null)
            }
        }
        val pairing = state.pairing
        Section(stringResource(Res.string.gwadmin_pairing)) {
            AdminHint(stringResource(Res.string.gwadmin_pairing_intro))
            ActionRow(codeTitle, Lucide.KeyRound) {
                forms.open(AdminForm(codeTitle, codeDetail, listOf(AdminField("platform", platformField, placeholder = "telegram"), AdminField("code", codeField)), approveWord) { v ->
                    model.approve(v["platform"].orEmpty().lowercase(), code = v["code"])
                })
            }
            if (pairing == null) return@Section
            for (request in pairing.pending) {
                Divider()
                AdminItemRow(
                    title = request.userName.ifBlank { request.userId },
                    detail = "${request.platform} · ${request.userId}",
                    icon = Lucide.UserCheck,
                    extra = stringResource(Res.string.gwadmin_pairing_waiting, request.ageMinutes),
                ) {
                    if (request.requestId.isNotBlank()) {
                        val ask = AdminAsk(approveWord, stringResource(Res.string.gwadmin_pairing_approve_detail, request.userName.ifBlank { request.userId }, request.platform), approveWord) {
                            model.approve(request.platform, requestId = request.requestId)
                        }
                        IconButton(Lucide.Check, contentDescription = stringResource(Res.string.gwadmin_pairing_approve_named, request.userName.ifBlank { request.userId }), onClick = { confirm.ask(ask) }, enabled = busy == null)
                    }
                }
            }
            if (pairing.pending.isNotEmpty()) {
                AdminButtons {
                    val clear = stringResource(Res.string.gwadmin_pairing_clear)
                    val ask = AdminAsk(clear, stringResource(Res.string.gwadmin_pairing_clear_detail), clear, destructive = true, run = model::clearPending)
                    Button(clear, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, enabled = busy == null)
                }
            }
            for (user in pairing.approved) {
                Divider()
                AdminItemRow(title = user.userName?.takeIf { it.isNotBlank() } ?: user.userId, detail = "${user.platform} · ${user.userId}", icon = Lucide.UserCheck) {
                    val revoke = stringResource(Res.string.gwadmin_pairing_revoke)
                    val ask = AdminAsk(revoke, stringResource(Res.string.gwadmin_pairing_revoke_detail, user.userName ?: user.userId, user.platform), revoke, destructive = true) {
                        model.revoke(user.platform, user.userId)
                    }
                    IconButton(Lucide.UserX, contentDescription = stringResource(Res.string.gwadmin_pairing_revoke_named, user.userName ?: user.userId), onClick = { confirm.ask(ask) }, enabled = busy == null)
                }
            }
        }
    }
    AdminFormDialog(forms.form, forms::dismiss)
    AdminConfirmDialog(confirm)
}
